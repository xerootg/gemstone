package io.github.xerootg.zunelauncher.motion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.tan

/**
 * How far the screen is turned as a card, in degrees: [rotationX] about its horizontal middle
 * (positive takes the top edge away from the viewer) and [rotationY] about its vertical middle
 * (positive takes the right edge away). Flat is exactly 0. Read it while drawing, in a
 * graphicsLayer, so a swing redraws layers and never recomposes a screen.
 */
class TiltState {
    private val aboutX = mutableFloatStateOf(0f)
    private val aboutY = mutableFloatStateOf(0f)
    private var pauses = 0

    /** Told when a screen starts or stops holding the tilt still. */
    internal var onPausedChange: () -> Unit = {}

    val rotationX: Float get() = aboutX.floatValue
    val rotationY: Float get() = aboutY.floatValue

    /** Some screen on show has asked for the tilt to rest. */
    val paused: Boolean get() = pauses > 0

    internal fun set(rotationX: Float, rotationY: Float) {
        aboutX.floatValue = rotationX
        aboutY.floatValue = rotationY
    }

    internal fun hold() {
        pauses++
        onPausedChange()
    }

    internal fun release() {
        pauses--
        onPausedChange()
    }
}

/** The turn of the screen; flat unless the app provides a running source. */
val LocalTilt = staticCompositionLocalOf { TiltState() }

/**
 * Asks for the tilt to rest while the calling screen is on show: no new swing starts, and a
 * swing already moving settles flat. Screens that do not turn with the device, such as the video
 * player, use it so the sensor can stop.
 */
@Composable
fun PauseTilt() {
    val tilt = LocalTilt.current
    DisposableEffect(tilt) {
        tilt.hold()
        onDispose { tilt.release() }
    }
}

/**
 * The screen turning as one rigid card about its centre, seen from the same viewing distance
 * the depth model draws with, so the card and everything placed in depth share one vanishing
 * point at the middle of the screen.
 */
object Card {
    /**
     * The layer camera distance for the viewing distance, given the screen's width in pixels.
     * The platform counts camera distance in units of 72 pixels.
     */
    fun cameraDistance(screenWidthPx: Float): Float = ZuneMotion.ViewingDistance * screenWidthPx / 272f / 72f

    /**
     * How far a part [depth] units behind the glass shifts across the card when the card turns
     * by [degrees], in its own depth before perspective draws it smaller. Behind the glass it
     * shifts toward the edge that came nearer; in front of the glass, the other way.
     */
    fun depthShift(depth: Float, degrees: Float): Float = depth * tan(Math.toRadians(degrees.toDouble())).toFloat()
}

/**
 * Turns a whole screen with the device. Put it at the top of a screen that takes part; what is
 * at depth 0 turns with the card and does not otherwise move.
 */
fun Modifier.zuneCard(): Modifier = composed {
    val tilt = LocalTilt.current
    val transition = LocalTransition.current
    graphicsLayer {
        val x = tilt.rotationX
        val y = tilt.rotationY
        // Flat: an ordinary layer, with no 3D transform to work out.
        if (x == 0f && y == 0f) return@graphicsLayer
        rotationX = x
        rotationY = y
        cameraDistance = Card.cameraDistance(transition.screenWidthPx)
    }
}

/**
 * Adds to this layer's translation the shift that a part [depth] units behind the glass makes as
 * the card it is on turns, so parts at different depths separate the way they would in a box
 * seen through a tilting window. The part is drawn smaller by its depth, and so is its shift.
 * Call it after setting the layer's own translation.
 */
fun GraphicsLayerScope.turnInDepth(tilt: TiltState, depth: Float, screenWidthPx: Float) {
    if (depth == 0f) return
    val x = tilt.rotationX
    val y = tilt.rotationY
    if (x == 0f && y == 0f) return
    val perspective = ZuneMotion.depthScale(depth)
    // The right edge going away brings the left edge nearer, so a part behind shifts left; the
    // top going away brings the bottom nearer, so it shifts down.
    translationX -= units(Card.depthShift(depth, y) * perspective, screenWidthPx)
    translationY += units(Card.depthShift(depth, x) * perspective, screenWidthPx)
}
