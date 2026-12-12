package io.github.xerootg.gemstone.sources.youtube

/**
 * One YouTube video from the subscription feed, recommendations, a playlist, a channel's uploads,
 * or search. Tapping it hands its watch URL off to YouTube (or the browser) rather than playing
 * in-app.
 */
data class YouTubeVideo(
    val videoId: String,
    val title: String,
    val channelName: String,
    val channelId: String?,
    val durationText: String,
    val publishedText: String,
    val viewsText: String,
    val thumbnailUrl: String?,
) {
    /** Row detail for feeds and search: channel, length and upload time (or views when no date). */
    val feedDetail: String
        get() = listOf(channelName, durationText, publishedText.ifEmpty { viewsText })
            .filter { it.isNotEmpty() }
            .joinToString(" · ")

    /** Row detail on a channel's own page, where the channel name is already the header. */
    val channelDetail: String
        get() = listOf(durationText, publishedText, viewsText)
            .filter { it.isNotEmpty() }
            .joinToString(" · ")
}

/** One subscribed YouTube channel; tapping it opens a page listing its uploaded videos. */
data class YouTubeChannel(
    val channelId: String,
    val title: String,
    val handle: String,
    val detail: String,
    val thumbnailUrl: String?,
) {
    /** Subtitle line on a channel row or page header. */
    val line: String
        get() = listOf(handle, detail)
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" · ")
}

/** One YouTube playlist (Watch Later, Liked, created or saved); tapping opens its videos. */
data class YouTubePlaylist(
    val playlistId: String,
    val title: String,
    val author: String,
    val countText: String,
    val thumbnailUrl: String?,
) {
    /** Subtitle line on a playlist row or page header. */
    val line: String
        get() = listOf(countText, author)
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" · ")
}

/** One page of YouTube items, plus the continuation token for the next page when more exist. */
data class YouTubePage<T>(val items: List<T>, val continuation: String?)

/** Why a YouTube videos request did not answer. */
enum class YouTubeTrouble {
    /** Not signed in, or the service turned the session down. */
    SignedOut,

    /** Offline, timed out, or switched off. */
    Unreachable,

    /** The service answered with an error. */
    Refused,

    /** The service's answer no longer matches what this client reads. */
    NeedsUpdate,
}

/** Outcome of one YouTube videos request. */
sealed interface YouTubeResult<out T> {
    data class Ok<T>(val page: YouTubePage<T>) : YouTubeResult<T>
    data class Failed(val trouble: YouTubeTrouble) : YouTubeResult<Nothing>
}
