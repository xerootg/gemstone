package io.github.xerootg.gemstone.videos

import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.motion.HoldTiming
import io.github.xerootg.gemstone.motion.gemPress
import io.github.xerootg.gemstone.music.AlbumArt
import io.github.xerootg.gemstone.music.EmptyLine
import io.github.xerootg.gemstone.music.LoadingLine
import io.github.xerootg.gemstone.sources.youtube.YouTubeChannel
import io.github.xerootg.gemstone.sources.youtube.YouTubeInterface
import io.github.xerootg.gemstone.sources.youtube.YouTubeVideo
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemItemPage
import io.github.xerootg.gemstone.ui.GemToolbar
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.ToolbarAction
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.rememberPullDown

private const val NoChannelLinkHandler = "no app on this phone can open youtube links"

/**
 * One YouTube channel, as a Metro item page: its picture behind the header, its name and handle
 * or subscriber count, a button to open the channel in YouTube, and its uploaded videos in
 * thumbnail rows. Tapping a video opens it directly in YouTube; pulling down refreshes.
 */
@Composable
fun YouTubeChannelPage(app: GemApp, channel: YouTubeChannel, open: (Screen, HeroOrigin?) -> Unit) {
    val yt = app.youTubeVideos
    val context = LocalContext.current
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    val feed = remember(yt, channel.channelId) {
        YouTubeFeedState(scope, YouTubeVideo::videoId) { token, fresh -> yt.channelVideos(channel, token, fresh) }
    }
    DisposableEffect(feed) { onDispose { feed.reset() } }
    var linkError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(channel.channelId) {
        if (!feed.loadedOnce && !feed.loading) feed.load(fresh = false)
    }

    val listState = rememberLazyListState()
    WatchNearEnd(listState, feed.items.size, feed.continuation, feed::loadMore)
    val pull = rememberPullDown {
        linkError = null
        feed.load(fresh = true)
    }

    HoldTiming {
        GemItemPage(
            header = channel.title.lowercase(),
            title = channel.title,
            subtitle = channel.line.takeIf { it.isNotEmpty() },
            picture = channel.thumbnailUrl?.let { url ->
                { AlbumArt(url, gemUnits(295f), placeholder = false) }
            },
            listModifier = Modifier.nestedScroll(pull),
            listState = listState,
        ) {
            item(key = "toolbar") {
                GemToolbar(
                    listOf(
                        ToolbarAction(GemIcon.Open, "open channel in youtube") {
                            if (!openYouTubeUrl(context, YouTubeInterface.channelUrl(channel.channelId))) {
                                linkError = NoChannelLinkHandler
                            }
                        },
                    ),
                )
            }
            linkError?.let { line ->
                item(key = "link-error") { EmptyLine(line) }
            }
            feed.trouble?.let { problem ->
                item(key = "trouble") {
                    EmptyLine(
                        yt.troubleLine(problem),
                        Modifier.gemPress(highlight = palette.text) { feed.load(fresh = true) },
                    )
                }
            }
            if (feed.items.isEmpty()) {
                when {
                    feed.loading || !feed.loadedOnce -> item(key = "loading") { LoadingLine() }
                    feed.trouble == null -> item(key = "empty") { EmptyLine("no videos on this channel yet") }
                }
            }
            items(feed.items, key = { it.videoId }) { video ->
                YouTubeVideoRow(
                    video = video,
                    detail = video.channelDetail,
                    open = open,
                    showGoToChannel = false,
                    onOpenFailed = { linkError = NoChannelLinkHandler },
                )
            }
            if (feed.loadingMore) {
                item(key = "loading-more") { LoadingLine() }
            }
            feed.moreTrouble?.let { problem ->
                item(key = "more-trouble") {
                    EmptyLine(
                        yt.troubleLine(problem),
                        Modifier.gemPress(highlight = palette.text, onClick = feed::loadMore),
                    )
                }
            }
        }
    }
}
