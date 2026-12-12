package io.github.xerootg.gemstone.videos

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.motion.gemPress
import io.github.xerootg.gemstone.music.PictureRow
import io.github.xerootg.gemstone.music.rememberPlace
import io.github.xerootg.gemstone.sources.youtube.YouTubeChannel
import io.github.xerootg.gemstone.sources.youtube.YouTubeInterface
import io.github.xerootg.gemstone.sources.youtube.YouTubePlaylist
import io.github.xerootg.gemstone.sources.youtube.YouTubeResult
import io.github.xerootg.gemstone.sources.youtube.YouTubeTrouble
import io.github.xerootg.gemstone.sources.youtube.YouTubeVideo
import io.github.xerootg.gemstone.sources.ytmusic.YtMusicAccount
import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.EntryKind
import io.github.xerootg.gemstone.ui.GemList
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemTextBox
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.MenuAction
import io.github.xerootg.gemstone.ui.Status
import io.github.xerootg.gemstone.ui.rememberPullDown
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private const val NoLinkHandler = "no app on this phone can open youtube links"
private const val NoChannelReason = "this video did not name its channel"
private const val NearEndThreshold = 6

/**
 * Hands a YouTube watch, playlist, or channel link off to Android so the YouTube app (or browser)
 * opens it. Only https links are sent; returns false if no installed app handles web links.
 */
internal fun openYouTubeUrl(context: Context, url: String?): Boolean {
    if (url == null || !url.startsWith("https://")) return false
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}

/**
 * Paginated state for a YouTube list (subscriptions, recommendations, playlists, playlist videos,
 * channels, channel uploads, or search). Keeps existing items on screen during pull-to-refresh and
 * deduplicates items by [keyOf].
 */
internal class YouTubeFeedState<T>(
    private val scope: CoroutineScope,
    private val keyOf: (T) -> String,
    private val fetch: suspend (token: String?, fresh: Boolean) -> YouTubeResult<T>,
) {
    var items by mutableStateOf<List<T>>(emptyList())
        private set
    var continuation by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var loadingMore by mutableStateOf(false)
        private set
    var trouble by mutableStateOf<YouTubeTrouble?>(null)
        private set
    var moreTrouble by mutableStateOf<YouTubeTrouble?>(null)
        private set
    var loadedOnce by mutableStateOf(false)
        private set

    private var job: Job? = null
    private var generation = 0

    /** Whether nothing has come yet and the first page is on its way or yet to be asked for. */
    val waiting: Boolean get() = items.isEmpty() && (loading || !loadedOnce)

    /** [line] once the feed has been read and turned out to hold nothing, otherwise none. */
    fun emptyLine(line: String): String? = line.takeIf { items.isEmpty() && loadedOnce && !loading && trouble == null }

    fun load(fresh: Boolean) {
        val turn = ++generation
        job?.cancel()
        loading = true
        loadingMore = false
        trouble = null
        moreTrouble = null
        job = scope.launch {
            val result = fetch(null, fresh)
            if (turn != generation) return@launch
            loading = false
            loadedOnce = true
            when (result) {
                is YouTubeResult.Ok -> {
                    items = result.page.items
                    continuation = result.page.continuation
                    trouble = null
                    moreTrouble = null
                }
                is YouTubeResult.Failed -> {
                    trouble = result.trouble
                    if (result.trouble == YouTubeTrouble.SignedOut) {
                        items = emptyList()
                        continuation = null
                    }
                }
            }
        }
    }

    fun loadMore() {
        val token = continuation ?: return
        if (loading || loadingMore) return
        val turn = generation
        loadingMore = true
        moreTrouble = null
        job = scope.launch {
            val result = fetch(token, false)
            if (turn != generation) return@launch
            loadingMore = false
            when (result) {
                is YouTubeResult.Ok -> {
                    val seen = items.mapTo(HashSet(), keyOf)
                    items = items + result.page.items.filter { seen.add(keyOf(it)) }
                    continuation = result.page.continuation
                    moreTrouble = null
                }
                is YouTubeResult.Failed -> {
                    if (result.trouble == YouTubeTrouble.SignedOut) {
                        items = emptyList()
                        continuation = null
                        trouble = YouTubeTrouble.SignedOut
                        moreTrouble = null
                    } else {
                        moreTrouble = result.trouble
                    }
                }
            }
        }
    }

    fun reset() {
        generation++
        job?.cancel()
        items = emptyList()
        continuation = null
        loading = false
        loadingMore = false
        trouble = null
        moreTrouble = null
        loadedOnce = false
    }
}

/** Triggers [onNearEnd] when [state] scrolls within [NearEndThreshold] items of the end. */
@Composable
internal fun WatchNearEnd(state: LazyListState, itemCount: Int, continuation: String?, onNearEnd: () -> Unit) {
    val latest by rememberUpdatedState(onNearEnd)
    LaunchedEffect(state, itemCount, continuation) {
        if (continuation == null) return@LaunchedEffect
        snapshotFlow {
            val info = state.layoutInfo
            val total = info.totalItemsCount
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            total > 0 && lastVisible >= total - NearEndThreshold
        }.distinctUntilChanged().collect { near -> if (near) latest() }
    }
}

/**
 * The owner's YouTube subscription feed (newest uploads first), read only once the section is in
 * view and refreshed when pulled down. Without a sign-in it shows one row leading to sign-in.
 */
@Composable
internal fun YouTubeSubscriptionsSection(
    app: GemApp,
    shown: Boolean,
    open: (Screen, HeroOrigin?) -> Unit,
) {
    val yt = app.youTubeVideos
    val revision by yt.revision.collectAsState()
    val scope = rememberCoroutineScope()
    val feed = remember(yt, revision) {
        YouTubeFeedState(scope, YouTubeVideo::videoId) { token, fresh -> yt.subscriptions(token, fresh) }
    }
    SignedInFeed(
        app,
        feed,
        shown,
        signedOut = "your youtube subscription feed shows here once you sign in",
        empty = "no recent videos in your subscription feed",
        open = open,
        key = YouTubeVideo::videoId,
    ) { video, failed ->
        YouTubeVideoRow(video = video, detail = video.feedDetail, open = open, onOpenFailed = failed)
    }
}

/**
 * The owner's YouTube home recommendations, read only once the section is in view and refreshed
 * when pulled down. Without a sign-in it shows one row leading to sign-in.
 */
@Composable
internal fun YouTubeRecommendedSection(
    app: GemApp,
    shown: Boolean,
    open: (Screen, HeroOrigin?) -> Unit,
) {
    val yt = app.youTubeVideos
    val revision by yt.revision.collectAsState()
    val scope = rememberCoroutineScope()
    val feed = remember(yt, revision) {
        YouTubeFeedState(scope, YouTubeVideo::videoId) { token, fresh -> yt.recommended(token, fresh) }
    }
    SignedInFeed(
        app,
        feed,
        shown,
        signedOut = "your youtube recommendations show here once you sign in",
        empty = "no youtube recommendations right now",
        open = open,
        key = YouTubeVideo::videoId,
    ) { video, failed ->
        YouTubeVideoRow(video = video, detail = video.feedDetail, open = open, onOpenFailed = failed)
    }
}

/**
 * The owner's YouTube playlists (Watch Later, Liked, created and saved); tapping a playlist opens
 * a Metro page of its videos. Read only once in view and refreshed when pulled down.
 */
@Composable
internal fun YouTubePlaylistsSection(
    app: GemApp,
    shown: Boolean,
    open: (Screen, HeroOrigin?) -> Unit,
) {
    val yt = app.youTubeVideos
    val revision by yt.revision.collectAsState()
    val scope = rememberCoroutineScope()
    val feed = remember(yt, revision) {
        YouTubeFeedState(scope, YouTubePlaylist::playlistId) { token, fresh -> yt.playlists(token, fresh) }
    }
    SignedInFeed(
        app,
        feed,
        shown,
        signedOut = "your youtube playlists show here once you sign in",
        empty = "no youtube playlists yet",
        open = open,
        key = YouTubePlaylist::playlistId,
    ) { playlist, failed ->
        YouTubePlaylistRow(playlist = playlist, open = open, onOpenFailed = failed)
    }
}

/**
 * The owner's YouTube subscription list (channels); tapping a channel opens a Metro page of its
 * uploaded videos. Read only once in view and refreshed when pulled down.
 */
@Composable
internal fun YouTubeChannelsSection(
    app: GemApp,
    shown: Boolean,
    open: (Screen, HeroOrigin?) -> Unit,
) {
    val yt = app.youTubeVideos
    val revision by yt.revision.collectAsState()
    val scope = rememberCoroutineScope()
    val feed = remember(yt, revision) {
        YouTubeFeedState(scope, YouTubeChannel::channelId) { token, fresh -> yt.channels(token, fresh) }
    }
    SignedInFeed(
        app,
        feed,
        shown,
        signedOut = "your youtube subscriptions show here once you sign in",
        empty = "no youtube subscriptions yet",
        open = open,
        key = YouTubeChannel::channelId,
    ) { channel, failed ->
        YouTubeChannelRow(channel = channel, open = open, onOpenFailed = failed)
    }
}

/**
 * A feed that needs the YouTube sign-in, in the list frame: the loading line while the sign-in is
 * read and while the first page is, a row leading to sign-in without one, and otherwise the feed,
 * read once the section is [shown] and again when pulled down.
 */
@Composable
private fun <T> SignedInFeed(
    app: GemApp,
    feed: YouTubeFeedState<T>,
    shown: Boolean,
    signedOut: String,
    empty: String,
    open: (Screen, HeroOrigin?) -> Unit,
    key: (T) -> Any,
    row: @Composable (item: T, onOpenFailed: () -> Unit) -> Unit,
) {
    val yt = app.youTubeVideos
    val account by yt.accountState.collectAsState()
    val revision by yt.revision.collectAsState()
    DisposableEffect(feed) { onDispose { feed.reset() } }
    var linkError by remember { mutableStateOf<String?>(null) }
    val signedIn = account is YtMusicAccount.State.SignedIn
    LaunchedEffect(shown, revision, signedIn) {
        if (shown && signedIn && !feed.loadedOnce && !feed.loading) feed.load(fresh = false)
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
    GemList(
        Modifier.nestedScroll(pull),
        listState,
        loading = account is YtMusicAccount.State.Opening || (signedIn && feed.waiting),
        empty = feed.emptyLine(empty).takeIf { signedIn },
    ) {
        when (val state = account) {
            is YtMusicAccount.State.SignedOut -> item(key = "sign-in") { SignInRow(state.line ?: signedOut, signIn) }
            is YtMusicAccount.State.SignedIn -> feedRows(feed, yt::troubleLine, linkError, signIn, key) { item ->
                row(item) { linkError = NoLinkHandler }
            }
            YtMusicAccount.State.Opening -> Unit
        }
    }
}

/**
 * YouTube video search right inside the Videos twist: a search box at the top and paginated
 * thumbnail rows below it, all one form. Works whether signed in or signed out.
 */
@Composable
internal fun YouTubeSearchSection(
    app: GemApp,
    open: (Screen, HeroOrigin?) -> Unit,
) {
    val yt = app.youTubeVideos
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var draft by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var linkError by remember { mutableStateOf<String?>(null) }

    val feed = remember(yt, submitted) {
        YouTubeFeedState(scope, YouTubeVideo::videoId) { token, fresh -> yt.search(submitted, token, fresh) }
    }
    DisposableEffect(feed) { onDispose { feed.reset() } }
    LaunchedEffect(submitted) {
        if (submitted.isNotEmpty() && !feed.loadedOnce && !feed.loading) feed.load(fresh = false)
    }

    val listState = rememberLazyListState()
    WatchNearEnd(listState, feed.items.size, feed.continuation, feed::loadMore)

    GemList(
        state = listState,
        form = true,
        loading = submitted.isNotEmpty() && feed.waiting,
        empty = if (submitted.isEmpty()) "type words and tap search on the keyboard" else feed.emptyLine("no youtube videos found for \"$submitted\""),
    ) {
        item(key = "search") {
            GemTextBox(
                value = draft,
                onValueChange = { draft = it },
                prompt = "search youtube",
                kind = EntryKind.Search,
                onSearch = {
                    val query = draft.trim()
                    focus.clearFocus()
                    linkError = null
                    if (query.isEmpty()) {
                        submitted = ""
                        feed.reset()
                    } else if (query == submitted) {
                        feed.load(fresh = true)
                    } else {
                        submitted = query
                    }
                },
            )
        }
        if (submitted.isEmpty()) {
            linkError?.let { line -> item(key = "link-error") { Status(line) } }
            return@GemList
        }
        feedRows(feed, yt::troubleLine, linkError, signIn = null, key = YouTubeVideo::videoId) { video ->
            YouTubeVideoRow(video = video, detail = video.feedDetail, open = open, onOpenFailed = { linkError = NoLinkHandler })
        }
    }
}

/**
 * The rows of a YouTube feed in a list: the line when a link would not open, the trouble line (a
 * tap reads again) or, given [signIn], a row leading to sign-in when signed out, the feed's [row]s,
 * then the loading line while more are read and the trouble line when they could not be (a tap
 * tries again). The loading line before the first page and the empty line are the frame's; see
 * [YouTubeFeedState.waiting] and [YouTubeFeedState.emptyLine].
 */
internal fun <T> LazyListScope.feedRows(
    feed: YouTubeFeedState<T>,
    troubleLine: (YouTubeTrouble) -> String,
    linkError: String?,
    signIn: (() -> Unit)?,
    key: (T) -> Any,
    row: @Composable (T) -> Unit,
) {
    linkError?.let { line -> item(key = "link-error") { Status(line) } }
    feed.trouble?.let { problem ->
        item(key = "trouble") {
            if (problem == YouTubeTrouble.SignedOut && signIn != null) {
                SignInRow(troubleLine(problem), signIn)
            } else {
                Status(troubleLine(problem), Modifier.gemPress(highlight = LocalPalette.current.text) { feed.load(fresh = true) })
            }
        }
    }
    items(feed.items, key = key) { row(it) }
    if (feed.loadingMore) item(key = "loading-more") { Status("loading", busy = true) }
    feed.moreTrouble?.let { problem ->
        item(key = "more-trouble") {
            Status(troubleLine(problem), Modifier.gemPress(highlight = LocalPalette.current.text, onClick = feed::loadMore))
        }
    }
}

@Composable
internal fun SignInRow(detail: String, onSignIn: () -> Unit) {
    GemRow(
        title = "sign in to youtube",
        detail = detail,
        detailLines = AllLines,
        onClick = onSignIn,
    )
}

/**
 * One YouTube video in the Metro thumbnail-row look ([PictureRow]). Tapping opens the video
 * directly in YouTube; holding offers opening the video, going to the channel inside gemstone, or
 * opening the channel in YouTube.
 */
@Composable
internal fun YouTubeVideoRow(
    video: YouTubeVideo,
    detail: String,
    open: (Screen, HeroOrigin?) -> Unit,
    showGoToChannel: Boolean = true,
    playlistId: String? = null,
    onOpenFailed: () -> Unit,
) {
    val context = LocalContext.current
    val overlay = LocalOverlay.current
    val openVideo = {
        if (!openYouTubeUrl(context, YouTubeInterface.watchUrl(video.videoId, playlistId))) onOpenFailed()
    }
    PictureRow(
        title = video.title,
        detail = detail,
        artwork = video.thumbnailUrl,
        modifier = Modifier,
        onLongClick = {
            val channelId = video.channelId
            val channelBlocked = if (channelId == null) NoChannelReason else null
            val actions = buildList {
                add(MenuAction("open in youtube") { openVideo() })
                if (showGoToChannel) {
                    add(
                        MenuAction("go to channel", blocked = channelBlocked) {
                            if (channelId != null) {
                                open(
                                    Screen.YouTubeChannel(
                                        YouTubeChannel(
                                            channelId = channelId,
                                            title = video.channelName.ifBlank { "channel" },
                                            handle = "",
                                            detail = "",
                                            thumbnailUrl = null,
                                        ),
                                    ),
                                    null,
                                )
                            }
                        },
                    )
                }
                add(
                    MenuAction("open channel in youtube", blocked = channelBlocked) {
                        if (channelId != null && !openYouTubeUrl(context, YouTubeInterface.channelUrl(channelId))) onOpenFailed()
                    },
                )
            }
            overlay.show(video.title, actions)
        },
        onClick = openVideo,
    )
}

/** One YouTube playlist row; tapping opens its videos page inside gemstone. */
@Composable
private fun YouTubePlaylistRow(
    playlist: YouTubePlaylist,
    open: (Screen, HeroOrigin?) -> Unit,
    onOpenFailed: () -> Unit,
) {
    val context = LocalContext.current
    val overlay = LocalOverlay.current
    val name = rememberPlace()
    val cover = rememberPlace()
    val openPage = {
        open(Screen.YouTubePlaylist(playlist), HeroOrigin("yt-playlist-${playlist.playlistId}", name.rect, cover.rect))
    }
    PictureRow(
        title = playlist.title,
        detail = playlist.line,
        artwork = playlist.thumbnailUrl,
        modifier = Modifier,
        name = name,
        cover = cover,
        onLongClick = {
            overlay.show(
                playlist.title,
                listOf(
                    MenuAction("open playlist") { openPage() },
                    MenuAction("open in youtube") {
                        if (!openYouTubeUrl(context, YouTubeInterface.playlistUrl(playlist.playlistId))) onOpenFailed()
                    },
                ),
            )
        },
        onClick = openPage,
    )
}

/** One subscribed YouTube channel row; tapping opens its uploads page inside gemstone. */
@Composable
private fun YouTubeChannelRow(
    channel: YouTubeChannel,
    open: (Screen, HeroOrigin?) -> Unit,
    onOpenFailed: () -> Unit,
) {
    val context = LocalContext.current
    val overlay = LocalOverlay.current
    val name = rememberPlace()
    val cover = rememberPlace()
    val openPage = {
        open(Screen.YouTubeChannel(channel), HeroOrigin("yt-channel-${channel.channelId}", name.rect, cover.rect))
    }
    PictureRow(
        title = channel.title,
        detail = channel.line,
        artwork = channel.thumbnailUrl,
        modifier = Modifier,
        name = name,
        cover = cover,
        onLongClick = {
            overlay.show(
                channel.title,
                listOf(
                    MenuAction("open channel") { openPage() },
                    MenuAction("open in youtube") {
                        if (!openYouTubeUrl(context, YouTubeInterface.channelUrl(channel.channelId))) onOpenFailed()
                    },
                ),
            )
        },
        onClick = openPage,
    )
}
