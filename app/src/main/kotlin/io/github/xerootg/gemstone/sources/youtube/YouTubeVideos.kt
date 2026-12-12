package io.github.xerootg.gemstone.sources.youtube

import io.github.xerootg.gemstone.sources.ytmusic.YtMusicAccount
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * YouTube video browsing (subscription feed, recommendations, playlists, playlist videos,
 * subscription list, channel uploads and search) backed by the shared [account] and switched by
 * [enabled]. Clears its in-memory cache whenever the account session changes or YouTube videos is
 * turned off.
 */
class YouTubeVideos internal constructor(
    private val client: YouTubeClient,
    val account: YtMusicAccount,
    val enabled: StateFlow<Boolean>,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    val accountState: StateFlow<YtMusicAccount.State> get() = account.state
    val revision: StateFlow<Int> get() = account.revision

    init {
        account.onChange(client::forget)
        scope.launch { enabled.collect { on -> if (!on) client.forget() } }
    }

    suspend fun subscriptions(token: String? = null, fresh: Boolean = false): YouTubeResult<YouTubeVideo> =
        guard { client.subscriptions(token, fresh, YouTubeParser::subscriptions) }

    suspend fun recommended(token: String? = null, fresh: Boolean = false): YouTubeResult<YouTubeVideo> =
        guard { client.recommended(token, fresh, YouTubeParser::recommended) }

    suspend fun playlists(token: String? = null, fresh: Boolean = false): YouTubeResult<YouTubePlaylist> =
        guard { client.playlists(token, fresh, YouTubeParser::playlists) }

    suspend fun playlistVideos(playlist: YouTubePlaylist, token: String? = null, fresh: Boolean = false): YouTubeResult<YouTubeVideo> =
        guard { client.playlistVideos(playlist.playlistId, token, fresh, YouTubeParser::playlistVideos) }

    suspend fun channels(token: String? = null, fresh: Boolean = false): YouTubeResult<YouTubeChannel> =
        guard { client.channels(token, fresh, YouTubeParser::channels) }

    suspend fun channelVideos(channel: YouTubeChannel, token: String? = null, fresh: Boolean = false): YouTubeResult<YouTubeVideo> =
        guard { client.channelVideos(channel.channelId, token, fresh) { YouTubeParser.channelVideos(it, channel) } }

    suspend fun search(query: String, token: String? = null, fresh: Boolean = false): YouTubeResult<YouTubeVideo> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return YouTubeResult.Ok(YouTubePage(emptyList(), null))
        return guard { client.search(trimmed, token, fresh, YouTubeParser::search) }
    }

    /** Plain, specific error line for each failure kind. */
    fun troubleLine(trouble: YouTubeTrouble): String = when (trouble) {
        YouTubeTrouble.SignedOut -> YtMusicAccount.DROPPED
        YouTubeTrouble.Unreachable -> "cannot reach youtube: check your connection, then tap to try again"
        YouTubeTrouble.Refused -> "youtube answered with an error: tap to try again"
        YouTubeTrouble.NeedsUpdate -> "youtube videos needs an update"
    }

    private suspend fun <T> guard(read: suspend () -> YouTubePage<T>): YouTubeResult<T> = try {
        YouTubeResult.Ok(read())
    } catch (e: YouTubeException) {
        YouTubeResult.Failed(
            when (e.kind) {
                YouTubeException.Kind.SignedOut -> YouTubeTrouble.SignedOut
                YouTubeException.Kind.Unreachable -> YouTubeTrouble.Unreachable
                YouTubeException.Kind.Refused -> YouTubeTrouble.Refused
                YouTubeException.Kind.Changed -> YouTubeTrouble.NeedsUpdate
            },
        )
    }
}

/** Builds [YouTubeVideos] wired to [http], [account] and [enabled]. */
fun youTubeVideos(http: OkHttpClient, account: YtMusicAccount, enabled: StateFlow<Boolean>): YouTubeVideos =
    YouTubeVideos(
        YouTubeClient(http, enabled = { enabled.value }, holder = account.holder),
        account,
        enabled,
    )
