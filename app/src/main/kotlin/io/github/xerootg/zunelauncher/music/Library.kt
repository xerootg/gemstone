package io.github.xerootg.zunelauncher.music

import io.github.xerootg.zunelauncher.ui.AllLines
import io.github.xerootg.zunelauncher.ui.hangFrom
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.Artwork
import io.github.xerootg.zunelauncher.media.MarketProvider
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.MediaSource
import io.github.xerootg.zunelauncher.media.Mixes
import io.github.xerootg.zunelauncher.media.Playable
import io.github.xerootg.zunelauncher.media.Playback
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.ZuneMotion
import io.github.xerootg.zunelauncher.offline.KeptGroup
import io.github.xerootg.zunelauncher.offline.Offline
import io.github.xerootg.zunelauncher.offline.groupEntries
import io.github.xerootg.zunelauncher.offline.itemEntries
import io.github.xerootg.zunelauncher.sources.troubleLine
import io.github.xerootg.zunelauncher.ui.LocalOverlay
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.MenuAction
import io.github.xerootg.zunelauncher.ui.OverlayState
import io.github.xerootg.zunelauncher.ui.ZuneText
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.zuneUnits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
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
 * [placeholder] false leaves the place empty instead. [standIn] is that square's look.
 */
@Composable
fun AlbumArt(
    artwork: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    placeholder: Boolean = true,
    standIn: StandIn? = null,
    missing: @Composable BoxScope.() -> Unit = {},
) = CroppedArt(artwork, size, size, modifier, placeholder, standIn = standIn, missing = missing)

/**
 * The square that holds a picture's place: [colour] filling it [inset] in from each edge. Left
 * out, it is the text colour faintly, edge to edge.
 */
class StandIn(val colour: Color, val inset: Dp = Dp(0f))

/**
 * Any artwork cropped to fill [width] by [height], loaded at the larger of the two, with the
 * same faint stand-in as [AlbumArt] until it arrives and when there is none. [alignment] is the
 * part of a picture of other proportions that is kept. A picture shown otherwise than cropped
 * passes its [scale]; one drawn larger than it needs to be sharp (a tile's zoomed crop) passes the
 * [loadSize] that is enough, so its decoded copy stays small.
 */
@Composable
fun CroppedArt(
    artwork: String?,
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
    placeholder: Boolean = true,
    alignment: Alignment = Alignment.Center,
    standIn: StandIn? = null,
    scale: ContentScale = ContentScale.Crop,
    loadSize: Dp? = null,
    missing: @Composable BoxScope.() -> Unit = {},
) {
    val loader = LocalArtwork.current
    val px = with(LocalDensity.current) { (loadSize ?: maxOf(width, height)).roundToPx() }
    // A rescan can replace a cover behind the same address, so load again after one, keeping
    // the old picture until the new one is ready.
    val generation by loader.generation.collectAsState()
    // So does a source saying this one cover changed.
    val versions by loader.versions.collectAsState()
    val version = artwork?.let { versions[it] } ?: 0
    // Rows are reused for other albums as lists scroll, so every change of cover starts afresh.
    val art = key(artwork, px) {
        produceState(cachedArt(loader, artwork, px), generation, version) {
            val fresh = cachedArt(loader, artwork, px)
            value = if (fresh.done || artwork == null) fresh else Art(loader.load(artwork, px), true)
        }.value
    }
    val palette = LocalPalette.current
    Box(modifier.size(width, height)) {
        val image = art.image
        when {
            image != null -> Image(image, contentDescription = null, modifier = Modifier.size(width, height), alignment = alignment, contentScale = scale)
            placeholder -> Box(
                Modifier.size(width, height)
                    .padding(standIn?.inset ?: Dp(0f))
                    .background(standIn?.colour ?: palette.text.copy(alpha = 0.2f)),
            )
        }
        // Over the square, not inside it, so an inset square does not move what is written on it.
        if (image == null && placeholder && art.done) missing()
    }
}

/** The gap a list leaves above its first line, in units. */
const val ListGap = 16f

/**
 * The line a library page shows where its list would be when there is nothing to list: 9 units
 * in, 16 down, a sentence that wraps keeping its lines close. Standing alone at the top of a
 * list, it comes after the list's [ListGap].
 */
@Composable
fun EmptyLine(text: String, modifier: Modifier = Modifier, color: Color = LocalPalette.current.text) {
    ZuneText(text, EmptyStyle, modifier.padding(start = zuneUnits(9f)).hangFrom(16f, EmptyStyle), color = color, maxLines = AllLines)
}

private val EmptyStyle = ZuneType.Note.copy(lineHeight = 21.sp)

/**
 * The empty line's place while a list is still being asked for, its trailing dots counting up
 * and starting over. It holds back for a moment first, so a list that comes at once (the
 * phone's own music, nearly always) does not flash it.
 */
@Composable
fun LoadingLine(modifier: Modifier = Modifier) {
    val dots by produceState(-1) {
        delay(ZuneMotion.frames(LOADING_DELAY).toLong())
        while (true) {
            value = (value + 1) % 4
            delay(ZuneMotion.frames(LOADING_DOT).toLong())
        }
    }
    if (dots >= 0) EmptyLine("loading" + ".".repeat(dots), modifier)
}

// Frames before the loading line shows, and between its dots.
private const val LOADING_DELAY = 15
private const val LOADING_DOT = 20

/**
 * What library rows can do: play, queue, start a mix, keep on the phone, and open deeper pages.
 * Playing something from the library, a mix included, also opens now playing, so the owner sees
 * it start. [labelOf] names an item's source where the owner needs telling apart, and is null
 * otherwise.
 */
class MusicActions(
    val source: MediaSource,
    val playback: Playback,
    private val saver: RatingSaver,
    private val overlay: OverlayState,
    private val scope: CoroutineScope,
    val open: (Screen, HeroOrigin?) -> Unit,
    val offline: Offline,
    mixes: Mixes,
    market: StateFlow<List<MarketProvider>>,
    val labelOf: (MediaId) -> String? = { null },
) {
    val mix = MixActions(mixes, market, overlay, scope) { play(it) }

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

    private fun queueing(items: List<Playable>) = listOf(
        MenuAction("play next") { playback.playNext(items) },
        MenuAction("add to queue") { playback.addToQueue(items) },
    )

    /** The long-press menu for one song: queueing it, a mix from it, liking or disliking it, and keeping it on the phone. */
    fun songMenu(song: Playable) {
        overlay.show(song.title, queueing(listOf(song)) + mix.songEntry(song) + ratingActions(source, saver, overlay, song) + offline.itemEntries(song))
    }

    /** The long-press menu for an artist, album or genre: queueing everything in it, and keeping it whole as [keepAs] where it can be. */
    fun menuFor(title: String, within: MediaId, keepAs: KeptGroup? = null) {
        scope.launch {
            val tracks = source.tracks(within)
            overlay.show(title, queueing(tracks) + keepAs?.let { offline.groupEntries(it, tracks) }.orEmpty())
        }
    }
}

@Composable
fun rememberMusicActions(app: ZuneApp, open: (Screen, HeroOrigin?) -> Unit): MusicActions {
    val overlay = LocalOverlay.current
    val scope = rememberCoroutineScope()
    val library = app.library
    val withMusic by library.withMusic.collectAsState()
    return remember(app, overlay, scope, open, withMusic) {
        MusicActions(library, app.playback, app.ratingSaver, overlay, scope, open, app.offline, app.mixes, app.market) { library.labelOf(it, withMusic) }
    }
}

/**
 * What an empty list inside one server's item says: why the server cannot be read, when it
 * cannot, since then the list is empty for that reason and not because the item has nothing.
 */
@Composable
fun emptyOrTrouble(app: ZuneApp, source: String, empty: String): String {
    val troubles by app.library.troubles.collectAsState()
    return troubles.firstOrNull { it.source == source }?.let { troubleLine(it.trouble) } ?: empty
}
