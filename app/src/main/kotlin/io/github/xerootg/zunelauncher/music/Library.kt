package io.github.xerootg.zunelauncher.music

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.Artwork
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.MediaSource
import io.github.xerootg.zunelauncher.media.Playable
import io.github.xerootg.zunelauncher.media.Playback
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.ui.LocalOverlay
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.MenuAction
import io.github.xerootg.zunelauncher.ui.OverlayState
import io.github.xerootg.zunelauncher.ui.ZuneText
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.zuneUnits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val LocalArtwork = staticCompositionLocalOf<Artwork> { error("no artwork loader provided") }

/**
 * Something from the source, asked again whenever the source says its content changed. Null
 * until the first answer arrives, so a screen never shows "empty" while it is still loading;
 * later answers replace the old one without passing through null. [load] runs off the main
 * thread, so what a screen derives from the answer does not cost frames either.
 */
@Composable
fun <T> rememberMedia(source: MediaSource, vararg keys: Any?, load: suspend MediaSource.() -> T): T? {
    val revision by source.revision.collectAsState()
    val state = produceState<T?>(null, revision, *keys) { value = withContext(Dispatchers.Default) { source.load() } }
    return state.value
}

private class Art(val image: ImageBitmap?, val done: Boolean)

private fun cachedArt(loader: Artwork, artwork: String?, px: Int): Art {
    val hit = artwork?.let { loader.cached(it, px) }
    return Art(hit, done = artwork == null || hit != null)
}

/**
 * An album cover at [size], loaded off the main thread. Until it arrives, and when there is
 * none, a faint square holds its place; [missing] draws over that square when there is none.
 * [placeholder] false leaves the place empty instead.
 */
@Composable
fun AlbumArt(
    artwork: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    placeholder: Boolean = true,
    missing: @Composable BoxScope.() -> Unit = {},
) {
    val loader = LocalArtwork.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    // A rescan can replace a cover behind the same address, so load again after one, keeping
    // the old picture until the new one is ready.
    val generation by loader.generation.collectAsState()
    // Rows are reused for other albums as lists scroll, so every change of cover starts afresh.
    val art = key(artwork, px) {
        produceState(cachedArt(loader, artwork, px), generation) {
            val fresh = cachedArt(loader, artwork, px)
            value = if (fresh.done || artwork == null) fresh else Art(loader.load(artwork, px), true)
        }.value
    }
    val palette = LocalPalette.current
    Box(modifier.size(size)) {
        val image = art.image
        when {
            image != null -> Image(image, contentDescription = null, modifier = Modifier.size(size), contentScale = ContentScale.Crop)
            placeholder -> Box(Modifier.size(size).background(palette.text.copy(alpha = 0.2f))) {
                if (art.done) missing()
            }
        }
    }
}

/** The line a library page shows where its list would be when there is nothing to list. */
@Composable
fun EmptyLine(text: String, modifier: Modifier = Modifier, maxLines: Int = 3) {
    ZuneText(text, ZuneType.Note, modifier.padding(start = zuneUnits(8f), top = zuneUnits(16f)), maxLines = maxLines)
}

/**
 * A long list read a page at a time: the first page as soon as it is shown, the next whenever
 * [more] is called, as a list does when it nears its end. When the source's content changes
 * the list starts over from the first page, keeping what it showed until that page arrives.
 */
@Stable
class Pages<T> internal constructor(private val scope: CoroutineScope, private val fetch: suspend (from: Int, count: Int) -> List<T>) {
    /** What has been read so far; null until the first page arrives. */
    var items by mutableStateOf<List<T>?>(null)
        private set

    /** Whether the last page has been read. */
    var done by mutableStateOf(false)
        private set

    private var job: Job? = null

    fun more() {
        if (done || job?.isActive == true) return
        val have = items ?: return restart()
        job = scope.launch {
            val page = withContext(Dispatchers.Default) { fetch(have.size, PAGE) }
            items = have + page
            done = page.size < PAGE
        }
    }

    internal fun restart() {
        job?.cancel()
        job = scope.launch {
            val page = withContext(Dispatchers.Default) { fetch(0, PAGE) }
            items = page
            done = page.size < PAGE
        }
    }

    private companion object {
        const val PAGE = 200
    }
}

@Composable
fun <T> rememberPages(source: MediaSource, fetch: suspend MediaSource.(from: Int, count: Int) -> List<T>): Pages<T> {
    val revision by source.revision.collectAsState()
    val scope = rememberCoroutineScope()
    val pages = remember(source, scope) { Pages(scope) { from, count -> source.fetch(from, count) } }
    LaunchedEffect(pages, revision) { pages.restart() }
    return pages
}

/**
 * What library rows can do: play, queue, and open deeper pages. Playing something from the
 * library also opens now playing, so the owner sees it start. [labelOf] names an item's
 * source where the owner needs telling apart, and is null otherwise.
 */
class MusicActions(
    val source: MediaSource,
    val playback: Playback,
    private val overlay: OverlayState,
    private val scope: CoroutineScope,
    val open: (Screen, HeroOrigin?) -> Unit,
    val labelOf: (MediaId) -> String? = { null },
) {
    fun play(items: List<Playable>, index: Int = 0) {
        if (items.isEmpty()) return
        playback.play(items, index)
        open(Screen.NowPlaying, null)
    }

    fun playAll(within: MediaId) {
        scope.launch { play(source.tracks(within)) }
    }

    fun queueAll(within: MediaId) {
        scope.launch { playback.addToQueue(source.tracks(within)) }
    }

    /** The long-press menu for songs. */
    fun menu(title: String, items: List<Playable>) {
        overlay.show(
            title,
            listOf(
                MenuAction("play next") { playback.playNext(items) },
                MenuAction("add to queue") { playback.addToQueue(items) },
            ),
        )
    }

    /** The long-press menu for an artist, album or genre: the same, for everything in it. */
    fun menuFor(title: String, within: MediaId) {
        scope.launch { menu(title, source.tracks(within)) }
    }
}

@Composable
fun rememberMusicActions(app: ZuneApp, open: (Screen, HeroOrigin?) -> Unit): MusicActions {
    val overlay = LocalOverlay.current
    val scope = rememberCoroutineScope()
    val library = app.library
    val withMusic by library.withMusic.collectAsState()
    return remember(app, overlay, scope, open, withMusic) {
        MusicActions(library, app.playback, overlay, scope, open) { library.labelOf(it, withMusic) }
    }
}
