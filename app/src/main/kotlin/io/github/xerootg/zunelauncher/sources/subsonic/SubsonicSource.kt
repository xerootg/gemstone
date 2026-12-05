package io.github.xerootg.zunelauncher.sources.subsonic

import io.github.xerootg.zunelauncher.media.Album
import io.github.xerootg.zunelauncher.media.Genre
import io.github.xerootg.zunelauncher.media.LateAddress
import io.github.xerootg.zunelauncher.media.LocalLibrary
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.MediaSource
import io.github.xerootg.zunelauncher.media.Shelf
import io.github.xerootg.zunelauncher.media.SourceAccess
import io.github.xerootg.zunelauncher.media.Stream
import io.github.xerootg.zunelauncher.media.Track
import io.github.xerootg.zunelauncher.sources.ServerCalls
import io.github.xerootg.zunelauncher.sources.ServerSource
import kotlinx.coroutines.flow.StateFlow
import java.util.TreeMap

/**
 * A server that speaks the Subsonic API, such as Navidrome, through one account. Everything is
 * asked of the server when wanted, a page at a time for the long lists; how answers are kept and
 * how trouble comes and goes is [ServerCalls].
 *
 * Nothing here holds a password: [client] signs with the token, key or (where the server
 * insists) password stored for the account, and the signed addresses for streams and covers
 * are made only when the player or the artwork loader asks for them.
 */
class SubsonicSource internal constructor(
    override val name: String,
    private val client: SubsonicClient,
    private val warn: (String) -> Unit,
    clock: () -> Long = System::currentTimeMillis,
) : ServerSource {
    private val map = SubsonicMapping(name)
    private val signedIn = client.auth != null

    // Where each read of the song list ended, in songs listed against the server's own places,
    // which run ahead wherever videos were left out; guarded by itself. See [songOffset].
    private val songPlaces = TreeMap<Int, Int>()

    private val calls = ServerCalls(signedIn, SourceAccess(audio = true, video = false), clock) {
        synchronized(songPlaces) { songPlaces.clear() }
    }

    override val shelves = setOf(Shelf.Music)
    override val access: StateFlow<SourceAccess> = calls.access
    override val revision: StateFlow<Int> = calls.revision

    override fun refresh() = calls.refresh()

    override fun retry() = calls.retry()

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

    private suspend fun call(endpoint: String, vararg params: Pair<String, String>): Response =
        calls.call(endpoint + params.joinToString("&", "?") { "${it.first}=${it.second}" }) { client.get(endpoint, params.toList()) }

    private suspend fun <T> guard(empty: T, block: suspend () -> T): T = calls.guard(empty, warn, block)

    internal companion object {
        /** The most songs or albums the API gives in one answer. */
        const val MAX_PAGE = 500
    }
}
