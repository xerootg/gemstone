package io.github.xerootg.zunelauncher.sources.ytmusic

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * Everything the YouTube Music web client's interface needs to answer, in one place.
 *
 * The service offers no public interface for other players, so this speaks the one its own web
 * client uses, as open-source players such as InnerTune do, and identifies itself the way they
 * do. These values WILL NEED UPDATING: the service changes its client versions, keys and the
 * shape of its answers without notice. When an answer stops looking as expected the provider
 * says it needs an update, and the fix belongs here and in [YtMusicParser], nowhere else.
 */
internal object YtMusicInterface {
    /** Where every call goes, each endpoint below under it. */
    val BASE: HttpUrl = "https://music.youtube.com/youtubei/v1/".toHttpUrl()

    const val BROWSE = "browse"
    const val SEARCH = "search"
    const val NEXT = "next"

    const val CLIENT_NAME = "WEB_REMIX"
    const val CLIENT_VERSION = "1.20220606.03.00"

    /**
     * The language answers are asked in. Always English, whatever the phone is set to: only
     * titles and credits are shown, and a credit is told from the words around it by [KINDS],
     * [COUNTS] and [LENGTHS], which are English.
     */
    const val LANGUAGE = "en"

    // The query parameters a call and a continuation are sent with.
    const val PARAM_KEY = "key"
    const val PARAM_PRETTY_PRINT = "prettyPrint"
    val CONTINUATION_PARAMS = listOf("ctoken", "continuation")
    const val PARAM_TYPE = "type"
    const val CONTINUATION_TYPE = "next"

    // The headers the web client sends besides its agent and where it comes from.
    const val HEADER_CLIENT_NAME = "X-YouTube-Client-Name"
    const val HEADER_CLIENT_VERSION = "X-YouTube-Client-Version"
    const val HEADER_ORIGIN = "X-Origin"

    /** The web client's public key, sent with every call as the web client sends it. */
    const val KEY = "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX30"

    const val ORIGIN = "https://music.youtube.com"
    const val REFERER = "https://music.youtube.com/"

    /** The web client runs in a browser, and the interface answers it as one. */
    const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/74.0.3729.157 Safari/537.36"

    /** What the stream extractor's own requests carry when it names no agent itself. */
    const val EXTRACTOR_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; rv:128.0) Gecko/20100101 Firefox/128.0"

    /** Where a web client's stream request says it comes from. */
    const val STREAM_ORIGIN = "https://www.youtube.com"

    /** Where a song's page is, which the stream extractor reads its streams from. */
    const val WATCH = "https://www.youtube.com/watch?v="

    // The public pages, by the ids the interface browses them under.
    const val HOME = "FEmusic_home"
    const val CHARTS = "FEmusic_charts"
    const val NEW_RELEASES = "FEmusic_new_releases_albums"
    const val MOODS_AND_GENRES = "FEmusic_moods_and_genres"

    // Search narrowed to one kind of result.
    const val SEARCH_SONGS = "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"
    const val SEARCH_ALBUMS = "EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D"
    const val SEARCH_ARTISTS = "EgWKAQIgAWoKEAkQChAFEAMQBA%3D%3D"
    const val SEARCH_PLAYLISTS = "EgeKAQQoADgBagwQDhAKEAMQBRAJEAQ%3D"

    /**
     * The shelves of an artist's page that hold the artist's own records, by their headings. The
     * others hold records they only appear on, playlists, videos and artists like them.
     */
    val ARTIST_RECORD_SHELVES = setOf("Albums", "Singles", "Singles & EPs", "EPs")

    // How an item says what it is.
    const val PAGE_ALBUM = "MUSIC_PAGE_TYPE_ALBUM"
    const val PAGE_AUDIOBOOK = "MUSIC_PAGE_TYPE_AUDIOBOOK"
    const val PAGE_PLAYLIST = "MUSIC_PAGE_TYPE_PLAYLIST"
    const val PAGE_ARTIST = "MUSIC_PAGE_TYPE_ARTIST"
    const val PAGE_USER_CHANNEL = "MUSIC_PAGE_TYPE_USER_CHANNEL"

    // The words an item's line starts with to say what kind it is, where it says so in words.
    val KINDS = setOf("Album", "Single", "EP", "Playlist", "Song", "Video", "Artist", "Episode", "Podcast")

    // The words after a number that make a part of an item's line a count or a length, not a name.
    val COUNTS = setOf(
        "view", "views", "play", "plays", "song", "songs", "track", "tracks", "episode", "episodes",
        "subscriber", "subscribers", "listener", "listeners", "like", "likes",
    )
    val LENGTHS = setOf("hr", "hrs", "hour", "hours", "min", "mins", "minute", "minutes", "sec", "secs", "second", "seconds")

    /** What separates the parts of an item's second line. */
    const val SEPARATOR = " • "
}
