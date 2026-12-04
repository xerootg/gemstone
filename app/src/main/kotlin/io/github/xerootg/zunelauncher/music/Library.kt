package io.github.xerootg.zunelauncher.music

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import kotlinx.coroutines.launch

val LocalArtwork = staticCompositionLocalOf<Artwork> { error("no artwork loader provided") }

/**
 * Something from the source, asked again whenever the source says its content changed. Null
 * until the first answer arrives, so a screen never shows "empty" while it is still loading;
 * later answers replace the old one without passing through null.
 */
@Composable
fun <T> rememberMedia(source: MediaSource, vararg keys: Any?, load: suspend MediaSource.() -> T): T? {
    val revision by source.revision.collectAsState()
    val state = produceState<T?>(null, revision, *keys) { value = source.load() }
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
    // Rows are reused for other albums as lists scroll, so every change of cover starts afresh.
    val art by produceState(cachedArt(loader, artwork, px), artwork, px) {
        value = cachedArt(loader, artwork, px)
        if (!value.done && artwork != null) value = Art(loader.load(artwork, px), true)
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
fun EmptyLine(text: String, modifier: Modifier = Modifier) {
    ZuneText(text, ZuneType.Note, modifier.padding(start = zuneUnits(8f), top = zuneUnits(16f)), maxLines = 3)
}

/**
 * What library rows can do: play, queue, and open deeper pages. Playing something from the
 * library also opens now playing, so the owner sees it start.
 */
class MusicActions(
    val source: MediaSource,
    val playback: Playback,
    private val overlay: OverlayState,
    private val scope: CoroutineScope,
    val open: (Screen, HeroOrigin?) -> Unit,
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
    return remember(app, overlay, scope, open) { MusicActions(app.localMedia, app.playback, overlay, scope, open) }
}
