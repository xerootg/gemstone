package io.github.xerootg.gemstone.pictures

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.motion.LocalTransition
import io.github.xerootg.gemstone.motion.Settle
import io.github.xerootg.gemstone.motion.GemMotion
import io.github.xerootg.gemstone.motion.gemPress
import io.github.xerootg.gemstone.motion.gemSnapFling
import io.github.xerootg.gemstone.sources.immich.ImmichSource
import io.github.xerootg.gemstone.sources.immich.Picture
import io.github.xerootg.gemstone.sources.immich.PictureFolder
import io.github.xerootg.gemstone.sources.troubleLine
import io.github.xerootg.gemstone.ui.FullScreenWindow
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.RoundButton
import io.github.xerootg.gemstone.ui.RoundSpec
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.gemFlingSpeed
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.heldTurn
import io.github.xerootg.gemstone.ui.rememberDisplayTurn
import io.github.xerootg.gemstone.ui.turning
import io.github.xerootg.gemstone.ui.Status
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long the slideshow shows each picture. */
private const val SlideMs = 5000L

/** The crossfade from one picture to the next in place, in frames. */
private const val CrossFade = 18

/**
 * Pictures either side of the one in view that are laid out ready, so a swipe shows them at once.
 * One each way: every preview laid out is a screenful of pixels in the artwork cache the music
 * covers share, and more would push those out for little gain.
 */
private const val Neighbours = 1

/** How long a line saying a share went wrong stays before it clears by itself. */
const val ShareLineMs = 6000L

/**
 * The full-screen viewer over the pictures of [folder], starting at [start]: each picture whole,
 * in the middle of the screen, with the next and previous a sideways swipe away across a thin
 * seam. Pinch or double tap to zoom (swiping waits until zoomed back out); a tap shows the
 * controls: back, the slideshow's play and pause, and share. The slideshow, playing from the
 * start when [slideshow] says so, shows each picture for a few seconds and crossfades to the next
 * in place, passing over videos and going round again after the last; zooming in stops it, and
 * the screen stays on while it plays. A video shows its poster with a play button that plays it
 * in the video player; it gives way to the slideshow's button while the controls are up, so the
 * middle of the screen holds one round button at a time. Turning the phone turns the picture into
 * place in its own frames ([rememberDisplayTurn]). Reading on as the end nears, and every failure,
 * is the folder's list's.
 */
/**
 * Whether a video's own play button shows with the viewer's controls [controls] of the way up:
 * while they come and go, fading against them, but not once they are fully up.
 */
fun posterPlayShows(controls: Float): Boolean = controls < 1f

@Composable
fun PictureViewer(app: GemApp, folder: PictureFolder, start: Int, slideshow: Boolean, open: (Screen, HeroOrigin?) -> Unit) {
    val palette = LocalPalette.current
    val source by app.pictures.source.collectAsState()
    var playing by rememberSaveable { mutableStateOf(slideshow) }
    val departing = LocalTransition.current.departing
    FullScreenWindow(keepScreenOn = playing && !departing, departing = departing)
    // The picture's surround follows the theme, as the video player's does.
    Box(Modifier.fillMaxSize().background(palette.background)) {
        when (val built = source) {
            null -> Box(Modifier.align(Alignment.Center)) { Status("loading", busy = true) }
            else -> PictureStrip(app, built, folder, start, playing, { playing = it }, open)
        }
    }
}

@Composable
private fun BoxScope.PictureStrip(
    app: GemApp,
    source: ImmichSource,
    folder: PictureFolder,
    start: Int,
    playing: Boolean,
    play: (Boolean) -> Unit,
    open: (Screen, HeroOrigin?) -> Unit,
) {
    val palette = LocalPalette.current
    val list = remember(source, folder) { app.pictures.list(source, folder) }
    LaunchedEffect(list) { list.more() }
    val items = list.items.orEmpty()
    val pager = rememberPagerState(initialPage = start) { items.size }
    val scope = rememberCoroutineScope()
    var shown by rememberSaveable { mutableStateOf(false) }
    var zoomed by remember { mutableStateOf(false) }
    var shareLine by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val turn = rememberDisplayTurn()
    LaunchedEffect(shareLine) {
        if (shareLine == null || shareLine == Sharing) return@LaunchedEffect
        delay(ShareLineMs)
        shareLine = null
    }

    // Reads on as the owner nears the end of what is in.
    LaunchedEffect(list) {
        snapshotFlow { pager.currentPage to (list.items?.size ?: 0) }.collect { (page, size) -> if (page >= size - Neighbours - 1) list.more() }
    }

    // The new picture fades up over the old one, which fades away together with it.
    val fade = remember { Animatable(1f) }
    var fadingFrom by remember { mutableStateOf<Picture?>(null) }
    // Keyed on the list being done too: reading on may finish it without adding a picture, and
    // the slideshow must then go round or stop rather than wait for ever.
    LaunchedEffect(playing, pager.currentPage, items.size, list.done) {
        if (!playing) return@LaunchedEffect
        // A video is passed over at once rather than shown as a slide.
        if (items.getOrNull(pager.currentPage)?.video != true) delay(SlideMs)
        // Past the last picture read so far, the rest is read first, and the slideshow carries
        // on once it lands; only after the very last does it go round to the start.
        val next = nextStill(items, pager.currentPage, wrap = list.done)
        if (next == null) {
            if (list.done) play(false) else list.more()
            return@LaunchedEffect
        }
        // In its own scope: the page changing restarts this effect, and must not cut the fade short.
        scope.launch {
            fadingFrom = items.getOrNull(pager.currentPage)
            fade.snapTo(0f)
            pager.scrollToPage(next)
            fade.animateTo(1f, tween(GemMotion.frames(CrossFade), easing = LinearEasing))
            fadingFrom = null
        }
    }
    LaunchedEffect(zoomed) { if (zoomed) play(false) }

    val controls by animateFloatAsState(
        if (shown) 1f else 0f,
        // A frame longer to show on a turned phone, the same to hide.
        tween(GemMotion.frames(if (!shown) 9 else if (turn.upright) 10 else 11), easing = Settle.Standard),
        label = "controls",
    )
    // A video's own play button stands where the slideshow's does, so it fades out as the controls
    // fade in, and is gone while they are up.
    val poster by remember { derivedStateOf { posterPlayShows(controls) } }

    val loader = app.fullPictures
    // Turning with the phone, so the picture and the fade over it turn as one.
    Box(Modifier.fillMaxSize().turning(turn)) {
        HorizontalPager(
            pager,
            Modifier.fillMaxSize(),
            pageSpacing = gemUnits(4f),
            beyondViewportPageCount = Neighbours,
            userScrollEnabled = !zoomed,
            key = { items.getOrNull(it)?.id ?: it },
            // A let-go picture lands as every other release in the launcher does; past the first or
            // last, the strip gives way as a whole and the picture keeps its shape.
            flingBehavior = gemFlingSpeed().let { fling -> remember(pager, fling) { gemSnapFling(pager, fling) } },
        ) { index ->
            val picture = items.getOrNull(index) ?: return@HorizontalPager
            val current = index == pager.currentPage
            val zoom = remember(picture.id) { Zoom() }
            LaunchedEffect(current) { if (!current) zoom.reset() }
            if (current) LaunchedEffect(zoom) { snapshotFlow { zoom.zoomed }.collect { zoomed = it } }
            // The incoming picture stays opaque under the outgoing one fading away, so the screen
            // never dims between two pictures.
            Box(Modifier.fillMaxSize()) {
                ZoomPicture(
                    picture,
                    zoom,
                    full = if (picture.video) null else source.fullSize(picture.id),
                    loader = loader,
                    description = "${if (picture.video) "video" else "picture"} ${index + 1}${if (list.done) " of ${items.size}" else ""}",
                    onTap = { shown = true },
                )
                if (picture.video && poster) {
                    RoundButton(
                        GemIcon.Play,
                        RoundSpec.TransportPlay,
                        Modifier.align(Alignment.Center).graphicsLayer { alpha = 1f - controls },
                        description = "play this video",
                    ) {
                        app.playback.playVideos(listOf(source.video(picture, folder.name)))
                        open(Screen.VideoPlayer, null)
                    }
                }
            }
        }
        fadingFrom?.let { old ->
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - fade.value }) {
                ZoomPicture(old, remember { Zoom() }, full = null, loader = loader, description = null, onTap = {})
            }
        }
    }

    // With no picture to tap (still loading, in trouble, or an empty folder), the screen itself
    // shows the controls, so back and the rest are never out of reach.
    if (items.isEmpty()) {
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "show the controls") { shown = true })
    }
    val trouble = list.trouble
    when {
        trouble != null -> Box(Modifier.align(Alignment.Center)) {
            Status(troubleLine(trouble), Modifier.gemPress(highlight = palette.text) { app.sources.retry(); list.retry() })
        }
        list.items == null -> Box(Modifier.align(Alignment.Center)) { Status("loading", busy = true) }
        items.isEmpty() && list.done -> Box(Modifier.align(Alignment.Center)) { Status("nothing in here") }
    }

    val present by remember { derivedStateOf { shown || controls > 0f } }
    if (present) {
        val picture = items.getOrNull(pager.currentPage)
        ViewerControls(
            upright = turn.upright,
            playing = playing,
            shareBlocked = if (picture?.video == true) NoVideoShare else null,
            shareLine = shareLine,
            onPlay = {
                play(!playing)
                // A slideshow starting gets the whole screen.
                if (!playing) shown = false
            },
            onShare = {
                // One share at a time: a second of the same picture would write over the first's file.
                if (picture != null && shareLine != Sharing) {
                    shareLine = Sharing
                    scope.launch { shareLine = app.pictureShare.share(context, source, picture.id) }
                }
            },
            onHide = { shown = false },
            modifier = Modifier.heldTurn(turn).graphicsLayer { alpha = controls },
        )
    }
}

/**
 * The next picture after [from] that is not a video, going round to the start after the last when
 * [wrap] says the list is whole; null when there is none to go to.
 */
internal fun nextStill(items: List<Picture>, from: Int, wrap: Boolean): Int? {
    val after = (from + 1 until items.size).firstOrNull { !items[it].video }
    if (after != null || !wrap) return after
    return (0 until minOf(from, items.size)).firstOrNull { !items[it].video }
}
