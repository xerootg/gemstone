package io.github.xerootg.gemstone.videos

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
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
import io.github.xerootg.gemstone.sources.youtube.YouTubeResult
import io.github.xerootg.gemstone.sources.youtube.YouTubeTrouble
import io.github.xerootg.gemstone.sources.youtube.YouTubeVideo
import io.github.xerootg.gemstone.sources.ytmusic.YtMusicAccount
import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.EntryKind
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemTextBox
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.MenuAction
import io.github.xerootg.gemstone.ui.RunOut
import io.github.xerootg.gemstone.ui.Status
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.listFoot
import io.github.xerootg.gemstone.ui.rememberPullDown
import io.github.xerootg.gemstone.ui.scrollBar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private const val NoLinkHandler = "no app on this phone can open youtube links"
private const val NoChannelReason = "this video did not name its channel"
private const val NearEndThreshold = 6

/**
 * Hands a YouTube watch or channel link off to Android so the YouTube app (or browser) opens it.
 * Only https links are sent; returns false if no installed app handles web links.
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
 * Paginated state for a YouTube list (subscriptions, channels, channel uploads, or search).
 * Keeps existing items on screen during pull-to-refresh and deduplicates items by [keyOf].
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
    val accountState by yt.accountState.collectAsState()
    val revision by yt.revision.collectAsState()
    val scope = rememberCoroutineScope()
    val feed = remember(yt, revision) {
        YouTubeFeedState(scope, YouTubeVideo::videoId) { token, fresh -> yt.subscriptions(token, fresh) }
    }
    DisposableEffect(feed) { onDispose { feed.reset() } }
    var linkError by remember { mutableStateOf<String?>(null) }

    when (val state = accountState) {
        YtMusicAccount.State.Opening -> return Status("loading", Modifier.padding(top = gemUnits(16f)), busy = true)
        is YtMusicAccount.State.SignedOut -> {
            SignInRow(
                detail = state.line ?: "your youtube subscription feed shows here once you sign in",
                onSignIn = { open(Screen.YtMusicWarning, null) },
            )
            return
        }
        is YtMusicAccount.State.SignedIn -> Unit
    }

    LaunchedEffect(shown, revision) {
        if (shown && !feed.loadedOnce && !feed.loading) feed.load(fresh = false)
    }

    val listState = rememberLazyListState()
    WatchNearEnd(listState, feed.items.size, feed.continuation, feed::loadMore)
    val pull = rememberPullDown {
        linkError = null
        feed.load(fresh = true)
    }
    val palette = LocalPalette.current

    LazyColumn(
        Modifier.fillMaxSize().nestedScroll(pull).scrollBar(listState),
        listState,
        contentPadding = PaddingValues(top = gemUnits(16f), bottom = listFoot() + gemUnits(RunOut)),
    ) {
        linkError?.let { line ->
            item(key = "link-error") { Status(line) }
        }
        feed.trouble?.let { problem ->
            item(key = "trouble") {
                if (problem == YouTubeTrouble.SignedOut) {
                    SignInRow(yt.troubleLine(problem)) { open(Screen.YtMusicWarning, null) }
                } else {
                    Status(
                        yt.troubleLine(problem),
                        Modifier.gemPress(highlight = palette.text) { feed.load(fresh = true) },
                    )
                }
            }
        }
        if (feed.items.isEmpty()) {
            when {
                feed.loading || !feed.loadedOnce -> item(key = "loading") { Status("loading", busy = true) }
                feed.trouble == null -> item(key = "empty") { Status("no recent videos in your subscription feed") }
            }
        }
        items(feed.items, key = { it.videoId }) { video ->
            YouTubeVideoRow(
                video = video,
                detail = video.feedDetail,
                open = open,
                onOpenFailed = { linkError = NoLinkHandler },
            )
        }
        if (feed.loadingMore) {
            item(key = "loading-more") { Status("loading", busy = true) }
        }
        feed.moreTrouble?.let { problem ->
            item(key = "more-trouble") {
                Status(
                    yt.troubleLine(problem),
                    Modifier.gemPress(highlight = palette.text, onClick = feed::loadMore),
                )
            }
        }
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
    val accountState by yt.accountState.collectAsState()
    val revision by yt.revision.collectAsState()
    val scope = rememberCoroutineScope()
    val feed = remember(yt, revision) {
        YouTubeFeedState(scope, YouTubeChannel::channelId) { token, fresh -> yt.channels(token, fresh) }
    }
    DisposableEffect(feed) { onDispose { feed.reset() } }
    var linkError by remember { mutableStateOf<String?>(null) }

    when (val state = accountState) {
        YtMusicAccount.State.Opening -> return Status("loading", Modifier.padding(top = gemUnits(16f)), busy = true)
        is YtMusicAccount.State.SignedOut -> {
            SignInRow(
                detail = state.line ?: "your youtube subscriptions show here once you sign in",
                onSignIn = { open(Screen.YtMusicWarning, null) },
            )
            return
        }
        is YtMusicAccount.State.SignedIn -> Unit
    }

    LaunchedEffect(shown, revision) {
        if (shown && !feed.loadedOnce && !feed.loading) feed.load(fresh = false)
    }

    val listState = rememberLazyListState()
    WatchNearEnd(listState, feed.items.size, feed.continuation, feed::loadMore)
    val pull = rememberPullDown {
        linkError = null
        feed.load(fresh = true)
    }
    val palette = LocalPalette.current

    LazyColumn(
        Modifier.fillMaxSize().nestedScroll(pull).scrollBar(listState),
        listState,
        contentPadding = PaddingValues(top = gemUnits(16f), bottom = listFoot() + gemUnits(RunOut)),
    ) {
        linkError?.let { line ->
            item(key = "link-error") { Status(line) }
        }
        feed.trouble?.let { problem ->
            item(key = "trouble") {
                if (problem == YouTubeTrouble.SignedOut) {
                    SignInRow(yt.troubleLine(problem)) { open(Screen.YtMusicWarning, null) }
                } else {
                    Status(
                        yt.troubleLine(problem),
                        Modifier.gemPress(highlight = palette.text) { feed.load(fresh = true) },
                    )
                }
            }
        }
        if (feed.items.isEmpty()) {
            when {
                feed.loading || !feed.loadedOnce -> item(key = "loading") { Status("loading", busy = true) }
                feed.trouble == null -> item(key = "empty") { Status("no youtube subscriptions yet") }
            }
        }
        items(feed.items, key = { it.channelId }) { channel ->
            YouTubeChannelRow(
                channel = channel,
                open = open,
                onOpenFailed = { linkError = NoLinkHandler },
            )
        }
        if (feed.loadingMore) {
            item(key = "loading-more") { Status("loading", busy = true) }
        }
        feed.moreTrouble?.let { problem ->
            item(key = "more-trouble") {
                Status(
                    yt.troubleLine(problem),
                    Modifier.gemPress(highlight = palette.text, onClick = feed::loadMore),
                )
            }
        }
    }
}

/**
 * YouTube video search right inside the Videos twist: a search box at the top and paginated
 * thumbnail rows below it. Works whether signed in or signed out.
 */
@Composable
internal fun YouTubeSearchSection(
    app: GemApp,
    open: (Screen, HeroOrigin?) -> Unit,
) {
    val yt = app.youTubeVideos
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val palette = LocalPalette.current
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

    Column(Modifier.fillMaxSize().imePadding()) {
        Spacer(Modifier.height(gemUnits(8f)))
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
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                Modifier.fillMaxSize().scrollBar(listState),
                listState,
                contentPadding = PaddingValues(top = gemUnits(8f), bottom = listFoot() + gemUnits(RunOut)),
            ) {
                linkError?.let { line ->
                    item(key = "link-error") { Status(line) }
                }
                if (submitted.isEmpty()) {
                    item(key = "prompt") { Status("type words and tap search on the keyboard") }
                    return@LazyColumn
                }
                feed.trouble?.let { problem ->
                    item(key = "trouble") {
                        Status(
                            yt.troubleLine(problem),
                            Modifier.gemPress(highlight = palette.text) { feed.load(fresh = true) },
                        )
                    }
                }
                if (feed.items.isEmpty()) {
                    when {
                        feed.loading || !feed.loadedOnce -> item(key = "loading") { Status("loading", busy = true) }
                        feed.trouble == null -> item(key = "empty") { Status("no youtube videos found for \"$submitted\"") }
                    }
                }
                items(feed.items, key = { it.videoId }) { video ->
                    YouTubeVideoRow(
                        video = video,
                        detail = video.feedDetail,
                        open = open,
                        onOpenFailed = { linkError = NoLinkHandler },
                    )
                }
                if (feed.loadingMore) {
                    item(key = "loading-more") { Status("loading", busy = true) }
                }
                feed.moreTrouble?.let { problem ->
                    item(key = "more-trouble") {
                        Status(
                            yt.troubleLine(problem),
                            Modifier.gemPress(highlight = palette.text, onClick = feed::loadMore),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SignInRow(detail: String, onSignIn: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(top = gemUnits(8f))) {
        GemRow(
            title = "sign in to youtube",
            detail = detail,
            detailLines = AllLines,
            onClick = onSignIn,
        )
    }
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
    onOpenFailed: () -> Unit,
) {
    val context = LocalContext.current
    val overlay = LocalOverlay.current
    val openVideo = {
        if (!openYouTubeUrl(context, YouTubeInterface.watchUrl(video.videoId))) onOpenFailed()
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
