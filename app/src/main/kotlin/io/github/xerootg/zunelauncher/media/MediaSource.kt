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
 * Lists that can be very long on a server (every album, every song, every film) are only asked
 * for a page at a time, in name order. Lists inside one thing (an artist, an album, a genre, a
 * season) come whole, but a server may cap them at [WITHIN_LIMIT]; the phone's own library
 * never does.
 *
 * The video calls have empty answers by default, so a source of music alone need not mention
 * them; [shelves] says which kinds of thing a source lists at all.
 */
interface MediaSource {
    /** The source part of every [MediaId] this source hands out. */
    val name: String

    /** The kinds of thing this source can list, whether or not it has any of them right now. */
    val shelves: Set<Shelf>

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

    /** [count] videos on [shelf] (films or clips), from place [from] in name order; fewer means the end. */
    suspend fun videoPage(shelf: Shelf, from: Int, count: Int): List<Video> = emptyList()

    /** [count] shows of all of them, from place [from] in name order; fewer means the end. */
    suspend fun showPage(from: Int, count: Int): List<Series> = emptyList()

    /** The seasons of [show], in their own order. */
    suspend fun seasons(show: MediaId): List<Series> = emptyList()

    /** The videos inside [within], a season: its episodes in their own order. */
    suspend fun videos(within: MediaId): List<Video> = emptyList()

    /**
     * The real address of a track or video this source handed out with a [LateAddress], with
     * any credentials it needs. Asked by the player at the moment of loading and never kept;
     * null when it cannot be played now (signed out, say). Sources whose items already carry
     * a readable URI need not answer.
     */
    suspend fun stream(id: MediaId): Stream? = null

    /** Like [stream], for artwork this source handed out as a [LateAddress], about [sizePx] across. */
    suspend fun cover(artwork: String, sizePx: Int): Stream? = null

    /**
     * Whether this source can tell anything about the artist of [id] beyond their music: a
     * biography, pictures and related artists. A source that keeps no such thing says false and
     * need not answer [artistInfo].
     */
    fun knowsArtists(id: MediaId): Boolean = false

    /**
     * What this source can tell about an artist: [id] is the artist, or a track, for its
     * artist. Null when it cannot be read now (signed out, server down or slow); [access] says
     * why where the whole source is in trouble. An artist the source knows nothing of is an
     * answer with nothing in it. Pictures are artwork as
     * anywhere else, so a picture whose address carries a sign-in is a [LateAddress].
     */
    suspend fun artistInfo(id: MediaId): ArtistInfo? = null

    /** Tells the source a track was played to its end, for servers that keep play counts. */
    suspend fun played(id: MediaId) {}

    /**
     * Tells the source how playing an item is going, for servers that remember where each
     * item was left so that another device can carry on from there. Sources that keep no such
     * thing need not answer.
     */
    suspend fun report(id: MediaId, report: PlayReport) {}

    /**
     * Null when the rating of [id] can be changed here; otherwise why not. A source that keeps
     * no ratings needs none of the rating calls. The answer only changes when [ratings] takes a
     * new value, so a screen that reads it after reading [ratings] stays up to date.
     */
    fun unratable(id: MediaId): Unratable? = if (id.kind == MediaId.Kind.Track) Unratable.KeepsNone else Unratable.NotASong

    /**
     * Each track's rating as this source last knew it. It takes a new value whenever one
     * changes, here or (once read again) wherever else the ratings are kept, so screens watch it.
     */
    val ratings: StateFlow<Ratings> get() = NoRatings

    /**
     * Sets the rating of [id] where this source keeps ratings. Null when it was saved; otherwise
     * why not, and [ratings] then shows what the source last knew. Never throws, and once begun
     * it finishes even if the caller goes away, so nothing is left half changed. Only asked
     * when [unratable] is null.
     */
    suspend fun rate(id: MediaId, rating: Rating): SourceTrouble? = SourceTrouble.Failed

    /**
     * Reads the ratings from where they are kept: the first time always, and after that only
     * with [again], which is asked when the owner may have changed them elsewhere and is let
     * through even just after a failure. Returns at once; [ratings] takes the answer.
     */
    fun loadRatings(again: Boolean = true) {}

    companion object {
        /** The most a server source returns for one artist, album or genre. */
        const val WITHIN_LIMIT = 500
    }
}

/**
 * A real address to load, with the request headers it needs. Lives only inside a load. [type]
 * is the MIME type when the address alone does not tell the player how to read it, as for a
 * server's adaptive stream; null to let the player find out from what it loads.
 */
class Stream(val uri: String, val headers: Map<String, String> = emptyMap(), val type: String? = null) {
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

/**
 * The kinds of thing sources list, each a section of its own on screen: the phone lists music
 * and its own clips, a music server music, a film server films and television.
 */
enum class Shelf {
    Music,
    Films,

    /** Shows, their seasons and episodes. */
    Television,

    /** Videos with no catalogue behind them: what the phone recorded or was given. */
    Clips,
}

/**
 * How playing an item is going: it [Stage.Started], is going on (sent now and then, and
 * whenever it pauses or resumes), or [Stage.Stopped], with the position it was at then.
 */
data class PlayReport(val stage: Stage, val positionMs: Long, val paused: Boolean) {
    enum class Stage { Started, Progress, Stopped }
}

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

/**
 * An artist as a source describes them: [biography] in plain text, empty when it has none;
 * [pictures] as artwork strings, the best first; and artists like them.
 */
data class ArtistInfo(val biography: String, val pictures: List<String>, val related: List<RelatedArtist>)

/**
 * An artist like another. [artist] is set when they are in the owner's library, so their own
 * page can open; null when the source only knows of them.
 */
data class RelatedArtist(val name: String, val picture: String?, val artist: Artist?)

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

/**
 * A film, an episode or a clip. [subtitle] is the player's second line (an episode's show);
 * [line] is the row's own detail (a film's year, an episode's number); [resumeMs] is where the
 * owner left off on a server that remembers it, zero when it starts from the beginning.
 * [sortName] is the name its source put it in order by, which lists file it under so that a
 * page read later never lands above one read earlier: a server that files "The Abyss" as
 * "abyss" lists it among the A's, and so must the screen.
 */
data class Video(
    override val id: MediaId,
    override val title: String,
    override val durationMs: Long,
    override val artwork: String?,
    override val uri: String,
    val shelf: Shelf = Shelf.Clips,
    override val subtitle: String = "",
    val line: String = "",
    val resumeMs: Long = 0,
    val sortName: String = title,
) : Playable

/**
 * A video that contains videos: a show, which holds seasons, or a season, which holds episodes.
 * [line] is its detail on a row, such as the years a show ran or how many episodes a season has;
 * [sortName] is as for [Video].
 */
data class Series(val id: MediaId, val title: String, val line: String, val artwork: String?, val sortName: String = title)
