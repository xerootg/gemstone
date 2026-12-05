package io.github.xerootg.zunelauncher.sources.subsonic

import io.github.xerootg.zunelauncher.media.Album
import io.github.xerootg.zunelauncher.media.Genre
import io.github.xerootg.zunelauncher.media.LateAddress
import io.github.xerootg.zunelauncher.media.LocalLibrary
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.MediaSource
import io.github.xerootg.zunelauncher.media.SourceAccess
import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.media.Stream
import io.github.xerootg.zunelauncher.media.Track
import io.github.xerootg.zunelauncher.media.Video
import io.github.xerootg.zunelauncher.sources.ServerSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.TreeMap

/**
 * A server that speaks the Subsonic API, such as Navidrome, through one account. Everything is
 * asked of the server when wanted, a page at a time for the long lists, and recent answers are
 * kept for a few minutes so the rows of a list asking for the same album do not each ask the
 * server.
 *
 * A call failing in a way that says the server cannot be used (no answer, a refused sign-in)
 * puts the source in trouble; an error about one item only empties that answer. The trouble
 * ends when one of the calls that failed answers again, or on [refresh] or [retry], and only
 * then are screens told to ask again: other calls succeeding meanwhile say nothing about the
 * server as a whole, and treating them as recovery would reload every list each time a row
 * loads on a flaky link. For [FAIL_FAST_MS] after a call says the server cannot be used, every
 * call that would go to the server fails at once the same way instead, and the app coming back
 * does not ask it again either, so a server out of reach (the phone away from home, say) does
 * not make each list wait out a timeout before the phone's own music shows; answers kept from
 * before still serve, and [retry] asks at once.
 *
 * Nothing here holds a password: [client] signs with the token, key or (where the server
 * insists) password stored for the account, and the signed addresses for streams and covers
 * are made only when the player or the artwork loader asks for them.
 */
class SubsonicSource internal constructor(
    override val name: String,
    private val client: SubsonicClient,
    private val warn: (String) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) : ServerSource {
    private val map = SubsonicMapping(name)
    private val signedIn = client.auth != null
    private val ready = SourceAccess(audio = true, video = false)

    private val _access = MutableStateFlow(if (signedIn) ready else SourceAccess(false, false, trouble = SourceTrouble.SignedOut))
    override val access: StateFlow<SourceAccess> = _access

    private val _revision = MutableStateFlow(0)
    override val revision: StateFlow<Int> = _revision

    private class Recent(val at: Long, val response: Response)

    // Recent answers by call, least used dropped first.
    private val recent = object : LinkedHashMap<String, Recent>(RECENT, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Recent>?) = size > RECENT
    }

    // The calls whose failure put the source in trouble, and when and how the server last
    // failed; all guarded by [failing].
    private val failing = HashSet<String>()
    private var failedAt = 0L
    private var failure: SubsonicException? = null

    // Where each read of the song list ended, in songs listed against the server's own places,
    // which run ahead wherever videos were left out; guarded by itself. See [songOffset].
    private val songPlaces = TreeMap<Int, Int>()

    @Volatile
    private var askedAt = clock()

    /**
     * Asks everything again when the server was in trouble, or when what was asked is getting
     * old: the app coming back is when the owner may have fixed the server or added music. A
     * server that failed only moments ago is left alone; asking it straight away would only make
     * the lists wait for it again.
     */
    override fun refresh() {
        if (!signedIn) return
        val now = clock()
        if (_access.value.trouble != null) {
            if (synchronized(failing) { now - failedAt < FAIL_FAST_MS }) return
        } else if (now - askedAt <= STALE_MS) {
            return
        }
        synchronized(recent) { recent.clear() }
        askAgain()
    }

    /** Asks the server again at once when it is in trouble: the owner tapped the line saying so. */
    override fun retry() {
        if (signedIn && _access.value.trouble != null) askAgain()
    }

    // Asked afresh, the server shows whether it is still in trouble.
    private fun askAgain() {
        synchronized(failing) {
            failing.clear()
            failure = null
            _access.value = ready
        }
        synchronized(songPlaces) { songPlaces.clear() }
        askedAt = clock()
        _revision.update { it + 1 }
    }

    override suspend fun artists() = guard(emptyList()) {
        call("getArtists").artists?.index.orEmpty()
            .flatMap { it.artist }
            .map(map::artist)
            .sortedBy { LocalLibrary.sortKey(it.name) }
    }

    override suspend fun albums(within: MediaId, limit: Int): List<Album> = guard(emptyList()) {
        if (within.source != name) return@guard emptyList()
        when (within.kind) {
            MediaId.Kind.Artist -> artistAlbums(within.key).take(limit.coerceAtMost(MediaSource.WITHIN_LIMIT))
            MediaId.Kind.Genre -> albumList("byGenre", 0, limit.coerceAtMost(MAX_PAGE), "genre" to within.key)
            else -> emptyList()
        }.sortedBy { LocalLibrary.sortKey(it.title) }
    }

    override suspend fun albumPage(from: Int, count: Int): List<Album> = guard(emptyList()) {
        paged(from, count, { offset, size -> albumList("alphabeticalByName", offset, size) }) { it }
    }

    override suspend fun tracks(within: MediaId): List<Track> = guard(emptyList()) {
        if (within.source != name) return@guard emptyList()
        when (within.kind) {
            MediaId.Kind.Album -> albumTracks(within.key)
            MediaId.Kind.Artist -> artistTracks(within.key)
            MediaId.Kind.Genre -> call("getSongsByGenre", "genre" to within.key, "count" to "${MediaSource.WITHIN_LIMIT}", "offset" to "0")
                .songsByGenre?.song.orEmpty().filterNot { it.isVideo }.map(map::track)
            else -> emptyList()
        }
    }

    override suspend fun trackPage(from: Int, count: Int): List<Track> = guard(emptyList()) {
        // The API's search with an empty query lists every song, which is how a client pages
        // through them all. Videos are left out, so the server's places are kept apart from
        // the songs listed here.
        val tracks = paged(songOffset(from), count, { offset, size ->
            call("search3", "query" to "", "songCount" to "$size", "songOffset" to "$offset", "artistCount" to "0", "albumCount" to "0")
                .searchResult3?.song.orEmpty()
        }) { song -> song.takeUnless { it.isVideo }?.let(map::track) }
        synchronized(songPlaces) { songPlaces[from + tracks.size] = tracks.end }
        tracks
    }

    // The server's place for the [from]th song listed here. Lists are read on from where the
    // last read ended, so the place is nearly always known; otherwise it is reckoned from the
    // nearest known place before, as if no videos lay between.
    private fun songOffset(from: Int): Int = synchronized(songPlaces) {
        val known = songPlaces.floorEntry(from) ?: return from
        known.value + (from - known.key)
    }

    override suspend fun genres(): List<Genre> = guard(emptyList()) {
        call("getGenres").genres?.genre.orEmpty().mapNotNull(map::genre).sortedBy { LocalLibrary.sortKey(it.name) }
    }

    /** Videos from these servers are not listed yet; music only. */
    override suspend fun videos(): List<Video> = emptyList()

    override suspend fun stream(id: MediaId): Stream? {
        if (!signedIn || id.source != name || id.kind != MediaId.Kind.Track) return null
        return Stream(client.url("stream", listOf("id" to id.key)).toString())
    }

    override suspend fun cover(artwork: String, sizePx: Int): Stream? {
        if (!signedIn || LateAddress.artSourceOf(artwork) != name) return null
        val key = LateAddress.artKeyOf(artwork) ?: return null
        return Stream(client.url("getCoverArt", listOf("id" to key, "size" to "$sizePx")).toString())
    }

    override suspend fun played(id: MediaId) {
        if (!signedIn || id.source != name || id.kind != MediaId.Kind.Track) return
        try {
            client.get("scrobble", listOf("id" to id.key, "submission" to "true"))
        } catch (e: SubsonicException) {
            // A missed play count is not worth troubling the owner with.
            warn("could not report a play: ${e.message}")
        }
    }

    private suspend fun artistAlbums(key: String): List<Album> =
        call("getArtist", "id" to key).artist?.album.orEmpty().map(map::album)

    private suspend fun albumTracks(key: String): List<Track> =
        SubsonicMapping.albumOrder(call("getAlbum", "id" to key).album?.song.orEmpty().filterNot { it.isVideo }.map(map::track))

    // The API has no call for an artist's songs: gather them album by album, up to the limit.
    private suspend fun artistTracks(key: String): List<Track> {
        val found = ArrayList<Track>()
        for (album in call("getArtist", "id" to key).artist?.album.orEmpty().sortedBy { LocalLibrary.sortKey(it.name ?: "") }) {
            if (found.size >= MediaSource.WITHIN_LIMIT) break
            found += albumTracks(album.id)
        }
        return found.take(MediaSource.WITHIN_LIMIT)
    }

    private suspend fun albumList(type: String, offset: Int, size: Int, vararg extra: Pair<String, String>): List<Album> =
        call("getAlbumList2", "type" to type, "size" to "$size", "offset" to "$offset", *extra).albumList2?.album.orEmpty().map(map::album)

    // The server answers at most MAX_PAGE at a time; a longer page is several calls. [keep]
    // drops what is not listed here (videos among songs); the end is decided on what the
    // server sent, so a page it thinned is never taken for the last, and reading goes on until
    // [count] are kept or the server runs out. No page is asked for more than is still wanted,
    // so nothing read is left over. What comes back knows the server's place after it.
    private suspend fun <E, T> paged(from: Int, count: Int, fetch: suspend (offset: Int, size: Int) -> List<E>, keep: (E) -> T?): Paged<T> {
        val found = Paged<T>(from)
        while (found.size < count) {
            val size = (count - found.size).coerceAtMost(MAX_PAGE)
            val page = fetch(found.end, size)
            found.end += page.size
            page.mapNotNullTo(found, keep)
            if (page.size < size) break
        }
        return found
    }

    private class Paged<T>(var end: Int) : ArrayList<T>()

    private suspend fun call(endpoint: String, vararg params: Pair<String, String>): Response {
        val key = endpoint + params.joinToString("&", "?") { "${it.first}=${it.second}" }
        val now = clock()
        synchronized(recent) { recent[key]?.takeIf { now - it.at < RECENT_MS } }?.let { return it.response }
        synchronized(failing) {
            failure?.takeIf { now - failedAt < FAIL_FAST_MS }?.let { throw SubsonicException(it.trouble, it.code) }
        }
        val response = try {
            client.get(endpoint, params.toList())
        } catch (e: SubsonicException) {
            if (e.aboutServer) {
                synchronized(failing) {
                    failing += key
                    failure = e
                    failedAt = clock()
                    _access.value = ready.copy(audio = false, trouble = e.trouble)
                }
            }
            throw e
        }
        synchronized(recent) { recent[key] = Recent(now, response) }
        // One of the calls that failed answering is the end of the trouble; lists shown empty
        // meanwhile are asked again, once.
        val over = synchronized(failing) {
            failing.remove(key).also {
                if (it) {
                    failing.clear()
                    failure = null
                    _access.value = ready
                }
            }
        }
        if (over) _revision.update { it + 1 }
        return response
    }

    /** Runs a call, turning a failure into [empty]; [call] has already said why, where it matters. */
    private suspend fun <T> guard(empty: T, block: suspend () -> T): T {
        if (!signedIn) return empty
        return try {
            block()
        } catch (e: SubsonicException) {
            warn(e.message.orEmpty())
            empty
        }
    }

    internal companion object {
        /** The most songs or albums the API gives in one answer. */
        const val MAX_PAGE = 500
        const val RECENT = 64
        const val RECENT_MS = 5 * 60 * 1000L
        const val STALE_MS = 15 * 60 * 1000L
        const val FAIL_FAST_MS = 60 * 1000L
    }
}
