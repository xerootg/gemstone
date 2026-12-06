package io.github.xerootg.zunelauncher.pictures

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import io.github.xerootg.zunelauncher.media.Stream
import io.github.xerootg.zunelauncher.music.CroppedArt
import io.github.xerootg.zunelauncher.sources.immich.Picture

/**
 * How far one picture is zoomed in and moved, in pixels from where it rests fitted and centred.
 * It never zooms out past fitted, nor in past [MOST], and is never moved further than keeps the
 * picture covering the screen in the direction it overhangs.
 */
@Stable
class Zoom {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    val zoomed: Boolean get() = scale > 1f

    /**
     * Zooms by [factor] about [focus] (from the middle of the screen) and moves by [pan], for a
     * picture drawn [content] large when fitted into a screen [box] large.
     */
    fun transform(focus: Offset, factor: Float, pan: Offset, content: Size, box: Size) {
        val next = (scale * factor).coerceIn(1f, MOST)
        val grown = next / scale
        offset = clamp(focus - (focus - offset) * grown + pan, next, content, box)
        scale = next
    }

    /** A double tap: zoomed out, it zooms in about [focus]; zoomed in, it goes back to fitted. */
    fun toggle(focus: Offset, content: Size, box: Size) = if (zoomed) reset() else transform(focus, DOUBLE_TAP, Offset.Zero, content, box)

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    companion object {
        const val MOST = 4f
        const val DOUBLE_TAP = 2.5f

        /** [offset] held so a picture [content] large at [scale] still covers [box] wherever it overhangs it. */
        fun clamp(offset: Offset, scale: Float, content: Size, box: Size): Offset {
            val x = ((content.width * scale - box.width) / 2f).coerceAtLeast(0f)
            val y = ((content.height * scale - box.height) / 2f).coerceAtLeast(0f)
            return Offset(offset.x.coerceIn(-x, x), offset.y.coerceIn(-y, y))
        }

        /** A picture [ratio] wide for each unit tall, fitted whole into [box]. */
        fun fitted(ratio: Float, box: Size): Size {
            if (box.width <= 0f || box.height <= 0f || ratio <= 0f) return box
            return if (box.width / box.height > ratio) Size(box.height * ratio, box.height) else Size(box.width, box.width / ratio)
        }
    }
}

/** Zoomed in past this, the screen-sized preview is no longer sharp, and the full-size picture is loaded. */
private const val FullFrom = 1.5f

/**
 * One picture of the viewer, shown whole in the middle of the screen at its screen-sized preview.
 * Pinching zooms it about the fingers and, once zoomed, one finger moves it; a double tap zooms in
 * where it lands, or back out; a single tap is [onTap]. While it is not zoomed one finger is left
 * to the strip of pictures to swipe. Zoomed in past [FullFrom], [full] is loaded through
 * [loader] and drawn over the preview once it arrives.
 */
@Composable
fun ZoomPicture(picture: Picture, zoom: Zoom, full: Stream?, loader: FullPictures, onTap: () -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize().clipToBounds()) {
        val box = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val content = Zoom.fitted(picture.ratio, box)
        val density = LocalDensity.current
        val width = with(density) { content.width.toDp() }
        val height = with(density) { content.height.toDp() }
        val screen = with(density) { minOf(box.width, box.height).toDp() }
        val tap by rememberUpdatedState(onTap)
        val wantsFull = full != null && zoom.scale > FullFrom
        val sharp by produceState<ImageBitmap?>(null, picture.id, wantsFull) {
            value = null
            if (wantsFull && full != null) value = loader.load(full)
        }
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(picture.id, box) {
                    detectTapGestures(
                        onTap = { tap() },
                        onDoubleTap = { at -> zoom.toggle(at - Offset(box.width / 2f, box.height / 2f), content, box) },
                    )
                }
                .pointerInput(picture.id, box) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.none { it.pressed }) break
                            // Two fingers always zoom; one moves the picture only once it is zoomed.
                            if (event.changes.count { it.pressed } < 2 && !zoom.zoomed) continue
                            val centroid = event.calculateCentroid(useCurrent = true)
                            if (centroid == Offset.Unspecified) continue
                            val factor = event.calculateZoom()
                            val pan = event.calculatePan()
                            if (factor == 1f && pan == Offset.Zero) continue
                            zoom.transform(centroid - Offset(box.width / 2f, box.height / 2f), factor, pan, content, box)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    }
                }
                .graphicsLayer {
                    scaleX = zoom.scale
                    scaleY = zoom.scale
                    translationX = zoom.offset.x
                    translationY = zoom.offset.y
                },
            contentAlignment = Alignment.Center,
        ) {
            CroppedArt(picture.artwork, width, height, placeholder = false, scale = ContentScale.Fit, loadSize = screen)
            sharp?.let { Image(it, contentDescription = null, modifier = Modifier.size(width, height), contentScale = ContentScale.Fit) }
        }
    }
}
