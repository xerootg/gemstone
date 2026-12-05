package io.github.xerootg.zunelauncher.media

import kotlinx.coroutines.flow.StateFlow

/**
 * What every place music and video can come from provides: the phone's own files, and servers.
 * The player and the screens only ever talk to this, so adding a source touches neither.
 *
 * Calls never throw for ordinary trouble (no permission, server down, signed out): they return
 * an empty list, and [access] says why. Artwork and playable URIs are plain strings so this
 * layer stays free of Android types; a `content://` string is read directly, and a
 * [LateAddress] is handed back to its source to turn into a real address at the moment of
 * loading, so nothing that carries a password or token ever sits in a list, the queue or the
 * media session.
 *
 * Lists that can be very long on a server (every album, every song) are only asked for a page
 * at a time, in name order. Lists inside one thing (an artist, an album, a genre) come whole,
 * but a server may cap them at [WITHIN_LIMIT]; the phone's own library never does.
 */
interface MediaSource {
    /** The source part of every [MediaId] this source hands out. */
    val name: String

    /** Whether music and video can be read right now, and if not, why. */
    val access: StateFlow<SourceAccess>

    /** Goes up whenever the content may have changed, so screens know to ask again. */
    val revision: StateFlow<Int>

    /** Every artist. Servers keep their own index of artists, small enough to send whole. */
    suspend fun artists(): List<Artist>

    /** Up to [limit] of the albums in [within]: an artist or a genre id; all of them by default. */
    suspend fun albums(within: MediaId, limit: Int = Int.MAX_VALUE): List<Album>

    /** [count] albums of all of them, from place [from] in name order; fewer means the end. */
    suspend fun albumPage(from: Int, count: Int): List<Album>

    /** The tracks inside [within]: an artist, album or genre id. An album's are in its own order. */
    suspend fun tracks(within: MediaId): List<Track>

    /** [count] tracks of all of them, from place [from]; fewer means the end. */
    suspend fun trackPage(from: Int, count: Int): List<Track>

    suspend fun genres(): List<Genre>

    suspend fun videos(): List<Video>

    /**
     * The real address of a track or video this source handed out with a [LateAddress], with
     * any credentials it needs. Asked by the player at the moment of loading and never kept;
     * null when it cannot be played now (signed out, say). Sources whose items already carry
     * a readable URI need not answer.
     */
    suspend fun stream(id: MediaId): Stream? = null

    /** Like [stream], for artwork this source handed out as a [LateAddress], about [sizePx] across. */
    suspend fun cover(artwork: String, sizePx: Int): Stream? = null

    /** Tells the source a track was played to its end, for servers that keep play counts. */
    suspend fun played(id: MediaId) {}

    companion object {
        /** The most a server source returns for one artist, album or genre. */
        const val WITHIN_LIMIT = 500
    }
}

/** A real address to load, with the request headers it needs. Lives only inside a load. */
class Stream(val uri: String, val headers: Map<String, String> = emptyMap()) {
    // A stream address may carry a token; keep it out of anything that prints this object.
    override fun toString() = "Stream"
}

/**
 * [videoLimited] means video can be read, but only the videos the owner picked: Android 14
 * and later let them hand over a chosen few instead of the whole library. [trouble] says why a
 * source that should have content cannot give it right now.
 */
data class SourceAccess(
    val audio: Boolean,
    val video: Boolean,
    val videoLimited: Boolean = false,
    val trouble: SourceTrouble? = null,
)

/** Why a source has nothing to give right now; each is one plain line on screen. */
enum class SourceTrouble {
    /** No account, or its saved sign-in could not be read back. */
    SignedOut,

    /** The server turned the user name, password or key down. */
    WrongSignIn,

    /** No answer: the address is wrong, the server is down, or the phone is offline. */
    Unreachable,

    /** The server answered over https with a certificate this phone does not trust. */
    Untrusted,

    /** The server answered, but with an error or something that is not its API. */
    Failed,
}

/** Anything the player can play, from any source. */
interface Playable {
    val id: MediaId
    val title: String

    /** The second line wherever the item is shown: the artist for a track. */
    val subtitle: String

    /** The album a track comes from; null for anything that has none. */
    val album: String? get() = null
    val artwork: String?
    val uri: String

    /** Zero when the source does not know. */
    val durationMs: Long
}

data class Artist(val id: MediaId, val name: String, val albumCount: Int, val trackCount: Int)

data class Album(
    val id: MediaId,
    val title: String,
    val artist: String,
    val year: Int?,
    val trackCount: Int,
    val artwork: String?,
)

data class Genre(val id: MediaId, val name: String)

data class Track(
    override val id: MediaId,
    override val title: String,
    val artist: String,
    val artistId: MediaId?,
    override val album: String,
    val albumId: MediaId?,
    /** Disc and position on that disc; null when untagged. */
    val disc: Int?,
    val trackNumber: Int?,
    override val durationMs: Long,
    override val artwork: String?,
    override val uri: String,
) : Playable {
    override val subtitle get() = artist
}

data class Video(
    override val id: MediaId,
    override val title: String,
    override val durationMs: Long,
    override val artwork: String?,
    override val uri: String,
) : Playable {
    override val subtitle get() = ""
}
