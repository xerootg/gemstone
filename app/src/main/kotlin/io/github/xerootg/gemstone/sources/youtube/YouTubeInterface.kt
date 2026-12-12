package io.github.xerootg.gemstone.sources.youtube

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * Everything YouTube's web client interface needs to answer for subscriptions, channels and
 * search, in one place.
 *
 * YouTube offers no public interface for a subscription feed, so this speaks the unofficial one its
 * web client uses, like the YouTube Music client does. These values WILL NEED UPDATING when the
 * service changes its client versions or response shapes; when an answer stops looking as expected
 * the UI says it needs an update, and the fix belongs here and in [YouTubeParser].
 */
internal object YouTubeInterface {
    /** Where every call goes, each endpoint below under it. */
    val BASE: HttpUrl = "https://www.youtube.com/youtubei/v1/".toHttpUrl()

    const val BROWSE = "browse"
    const val SEARCH = "search"

    const val CLIENT_NAME = "WEB"
    const val CLIENT_ID = "1"
    const val CLIENT_VERSION = "2.20250601.00.00"

    /** Always English, so relative dates, durations and view counts parse and read consistently. */
    const val LANGUAGE = "en"

    const val PARAM_PRETTY_PRINT = "prettyPrint"

    const val HEADER_CLIENT_NAME = "X-YouTube-Client-Name"
    const val HEADER_CLIENT_VERSION = "X-YouTube-Client-Version"
    const val HEADER_ORIGIN = "X-Origin"
    const val HEADER_AUTHORIZATION = "Authorization"

    /** The only host a session is ever sent to, and only over https. */
    const val HOST = "www.youtube.com"
    const val ORIGIN = "https://www.youtube.com"
    const val REFERER = "https://www.youtube.com/"

    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/136.0.0.0 Safari/537.36"

    /** Signed-in subscription feed (newest uploads from subscribed channels). */
    const val SUBSCRIPTIONS = "FEsubscriptions"

    /** Signed-in list of subscribed channels. */
    const val CHANNELS = "FEchannels"

    /** Browse parameter selecting a channel's Videos tab. */
    const val CHANNEL_VIDEOS_PARAMS = "EgZ2aWRlb3PyBgQKAjoA"

    /** Search filter parameter restricting results to videos. */
    const val SEARCH_VIDEOS_PARAMS = "EgIQAQ%3D%3D"

    const val WATCH_BASE = "https://www.youtube.com/watch?v="
    const val CHANNEL_BASE = "https://www.youtube.com/channel/"

    private val SAFE_VIDEO_ID = Regex("^[A-Za-z0-9_-]{1,32}$")
    private val SAFE_CHANNEL_ID = Regex("^[A-Za-z0-9_-]{1,64}$")

    /** Whether a session may go with a call to [url]: YouTube's own host over https only. */
    fun signable(url: HttpUrl): Boolean = url.isHttps && url.host == HOST

    /** The watch URL for [videoId], or null when [videoId] is not a plain YouTube id. */
    fun watchUrl(videoId: String): String? =
        if (SAFE_VIDEO_ID.matches(videoId)) "$WATCH_BASE$videoId" else null

    /** The channel URL for [channelId], or null when [channelId] is not a plain YouTube id. */
    fun channelUrl(channelId: String): String? =
        if (SAFE_CHANNEL_ID.matches(channelId)) "$CHANNEL_BASE$channelId" else null
}
