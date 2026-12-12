package io.github.xerootg.gemstone.videos

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import io.github.xerootg.gemstone.music.AlbumArt
import io.github.xerootg.gemstone.sources.youtube.YouTubeInterface
import io.github.xerootg.gemstone.sources.youtube.YouTubePlaylist
import io.github.xerootg.gemstone.sources.youtube.YouTubeVideo
import io.github.xerootg.gemstone.sources.ytmusic.YtMusicAccount
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemItemPage
import io.github.xerootg.gemstone.ui.GemToolbar
import io.github.xerootg.gemstone.ui.Status
import io.github.xerootg.gemstone.ui.ToolbarAction
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.rememberPullDown

private const val NoPlaylistLinkHandler = "no app on this phone can open youtube links"
private const val SignedOutPlaylist = "sign in to youtube to see videos in this playlist"

/**
 * One YouTube playlist, as a Metro item page: its cover behind the header, its name and video
 * count or creator, a button to open the playlist in YouTube, and its videos in thumbnail rows.
 * Tapping a video opens it in YouTube within this playlist; pulling down refreshes.
 */
@Composable
fun YouTubePlaylistPage(app: GemApp, playlist: YouTubePlaylist, open: (Screen, HeroOrigin?) -> Unit) {
    val yt = app.youTubeVideos
    val account by yt.accountState.collectAsState()
    val revision by yt.revision.collectAsState()
    val signedIn = account is YtMusicAccount.State.SignedIn
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val feed = remember(yt, playlist.playlistId, revision) {
        YouTubeFeedState(scope, YouTubeVideo::videoId) { token, fresh -> yt.playlistVideos(playlist, token, fresh) }
    }
    DisposableEffect(feed) { onDispose { feed.reset() } }
    var linkError by remember(playlist.playlistId, revision) { mutableStateOf<String?>(null) }

    LaunchedEffect(feed, signedIn) {
        if (signedIn && !feed.loadedOnce && !feed.loading) feed.load(fresh = false)
    }

    val listState = rememberLazyListState()
    WatchNearEnd(listState, feed.items.size, feed.continuation, feed::loadMore)
    val pull = rememberPullDown {
        if (signedIn) {
            linkError = null
            feed.load(fresh = true)
        }
    }
    val signIn = { open(Screen.YtMusicWarning, null) }

    HoldTiming {
        GemItemPage(
            header = playlist.title.lowercase(),
            title = playlist.title,
            subtitle = playlist.line.takeIf { it.isNotEmpty() },
            picture = playlist.thumbnailUrl?.let { url ->
                { AlbumArt(url, gemUnits(295f), placeholder = false) }
            },
            loading = account is YtMusicAccount.State.Opening || (signedIn && feed.waiting),
            empty = feed.emptyLine("no videos in this playlist yet").takeIf { signedIn },
            listModifier = Modifier.nestedScroll(pull),
            listState = listState,
        ) {
            item(key = "toolbar") {
                GemToolbar(
                    listOf(
                        ToolbarAction(GemIcon.Open, "open playlist in youtube") {
                            if (!openYouTubeUrl(context, YouTubeInterface.playlistUrl(playlist.playlistId))) {
                                linkError = NoPlaylistLinkHandler
                            }
                        },
                    ),
                )
            }
            linkError?.let { line -> item(key = "link-error") { Status(line) } }
            when (val state = account) {
                is YtMusicAccount.State.SignedOut -> item(key = "sign-in") { SignInRow(state.line ?: SignedOutPlaylist, signIn) }
                is YtMusicAccount.State.SignedIn -> feedRows(
                    feed,
                    yt::troubleLine,
                    linkError = null,
                    signIn = signIn,
                    key = YouTubeVideo::videoId,
                ) { video ->
                    YouTubeVideoRow(
                        video = video,
                        detail = video.feedDetail,
                        open = open,
                        playlistId = playlist.playlistId,
                        onOpenFailed = { linkError = NoPlaylistLinkHandler },
                    )
                }
                YtMusicAccount.State.Opening -> Unit
            }
        }
    }
}
