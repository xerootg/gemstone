package io.github.xerootg.gemstone.ui

import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.util.lerp
import io.github.xerootg.gemstone.motion.GemMotion
import io.github.xerootg.gemstone.motion.LocalAnimationsRemoved
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * How a full-screen page turns with the phone. The window changes the way it faces at once
 * ([FullScreenWindow] asks for no system animation), and the page puts the turn right in its own
 * frames: on the first frame laid out the new way, the picture is turned back and shaped as it
 * was, so nothing seems to have moved, and from there it turns and reshapes into place at an even
 * pace, a quarter turn in [QuarterTurnFrames] and a half turn in [HalfTurnFrames]. The controls
 * over it jump straight to their new places, except that coming back upright they first keep
 * their turned places, standing as they were, for [UprightHoldFrames].
 */

/** Frames a quarter turn of the picture takes, and a half turn. */
const val QuarterTurnFrames = 9
const val HalfTurnFrames = 10

/** Frames the controls keep their turned places when the phone comes back upright. */
const val UprightHoldFrames = 9

/**
 * Degrees the page must be turned, clockwise as drawn, to look as it did before the display went
 * from [from] to [to] quarter turns (Surface rotations, which turn what is drawn clockwise): 0, a
 * quarter either way, or a half turn, given as 180.
 */
fun turnBack(from: Int, to: Int): Float = when (Math.floorMod(to - from, 4)) {
    0 -> 0f
    1 -> -90f
    2 -> 180f
    else -> 90f
}

/** Frames putting right a turn of [degrees] takes. */
fun turnFrames(degrees: Float): Int = if (abs(degrees) == 180f) HalfTurnFrames else QuarterTurnFrames

/**
 * The size the turning page is laid out at in a room [width] by [height], with [left] of a turn
 * of [degrees] still to go: after a quarter turn it starts in the shape it had, the room's sides
 * swapped, and grows into the room's own shape; any other turn keeps the room's shape throughout.
 */
fun turnedSize(width: Int, height: Int, degrees: Float, left: Float): IntSize =
    if (abs(degrees) == 90f) {
        IntSize(lerp(width.toFloat(), height.toFloat(), left).roundToInt(), lerp(height.toFloat(), width.toFloat(), left).roundToInt())
    } else {
        IntSize(width, height)
    }

/**
 * One turn of the display, from [rememberDisplayTurn]: [degrees] as [turnBack] gives them, and how
 * far through it the page is. [upright] is the phone's way up as the controls should lay out.
 */
@Stable
class DisplayTurn internal constructor(val degrees: Float, private val uprightNow: Boolean, holds: Boolean) {
    internal val progress = Animatable(if (degrees == 0f) 1f else 0f)

    /** Whether the controls still keep their turned places, standing as they were. */
    internal var holding by mutableStateOf(holds)

    /** How much of the turn is still to go: 1 on its first frame, 0 once done. */
    val left: Float get() = 1f - progress.value

    /** Whether the controls lay out upright: as the phone is, but turned while they hold. */
    val upright: Boolean get() = uprightNow && !holding
}

/**
 * The display's last rotation and the way up the page last laid out, so each new rotation is told
 * once, as a turn from the last. The display's notice of a quarter turn and the configuration that
 * lays the page out the new way come in either order, and the configuration may even be read while
 * the display still gives its old rotation; the turn waits for both, so it starts on the frame laid
 * out the new way and neither the first nor the second of them cuts it short with a turn of nothing.
 */
internal class TurnMemory(private var rotation: Int, private var upright: Boolean) {
    var turn = DisplayTurn(0f, upright, holds = false)
        private set

    /** The turn to [rotation] with the page laid out [upright], or the last one while there is no new turn to tell. */
    fun next(rotation: Int, upright: Boolean, still: Boolean): DisplayTurn {
        val degrees = turnBack(this.rotation, rotation)
        val quarter = abs(degrees) == 90f
        // Nothing turned is nothing to tell, even with a new way up: that is a configuration read
        // before the display gave its new rotation, and the turn comes when it does. A quarter
        // turn always changes the way up, so one heard with the old way up is early too.
        if (degrees == 0f || (quarter && upright == this.upright)) return turn
        this.rotation = rotation
        this.upright = upright
        turn = DisplayTurn(degrees, upright, holds = upright && quarter && !still)
        return turn
    }
}

/**
 * The latest turn of the display, a new one each time it turns, running itself through. A turn
 * back to upright from either side holds the controls first ([DisplayTurn.upright]); with the
 * system's animations removed nothing is held and the picture is straight at once.
 */
@Composable
fun rememberDisplayTurn(): DisplayTurn {
    val rotation = rememberDisplayRotation()
    val upright = LocalConfiguration.current.orientation != Configuration.ORIENTATION_LANDSCAPE
    val still = LocalAnimationsRemoved.current
    val memory = remember { TurnMemory(rotation, upright) }
    val turn = remember(rotation, upright) { memory.next(rotation, upright, still) }
    LaunchedEffect(turn) {
        if (turn.degrees == 0f) return@LaunchedEffect
        launch {
            delay(GemMotion.frames(UprightHoldFrames).toLong())
            turn.holding = false
        }
        turn.progress.animateTo(1f, tween(GemMotion.frames(turnFrames(turn.degrees)), easing = LinearEasing))
    }
    return turn
}

/**
 * The display's rotation, heard as it changes. A quarter turn also brings a new configuration,
 * and the display is read again with it, so the turn starts on the very frame laid out the new
 * way rather than when the display's own notice arrives; a half turn brings no configuration
 * and is heard by the notice alone.
 */
@Composable
private fun rememberDisplayRotation(): Int {
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    var heard by remember(view) { mutableIntStateOf(view.display?.rotation ?: Surface.ROTATION_0) }
    DisposableEffect(view) {
        val displays = view.context.getSystemService(DisplayManager::class.java)
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayChanged(displayId: Int) {
                val shown = view.display ?: return
                if (shown.displayId == displayId) heard = shown.rotation
            }

            override fun onDisplayAdded(displayId: Int) = Unit

            override fun onDisplayRemoved(displayId: Int) = Unit
        }
        displays?.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        onDispose { displays?.unregisterDisplayListener(listener) }
    }
    return remember(configuration, heard) { view.display?.rotation ?: heard }
}

/**
 * Lays the page out as [turn] says: on its first frame turned back and in the shape it had, then
 * turning and reshaping into the room, about its middle.
 */
fun Modifier.turning(turn: DisplayTurn): Modifier = turnedBy(turn) { turn.left }

/**
 * Lays the controls out turned back as they stood while [turn] holds them (see
 * [DisplayTurn.upright]), and straight the rest of the time: they never turn by degrees.
 */
fun Modifier.heldTurn(turn: DisplayTurn): Modifier = turnedBy(turn) { if (turn.holding) 1f else 0f }

private fun Modifier.turnedBy(turn: DisplayTurn, left: () -> Float): Modifier = layout { measurable, constraints ->
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    val remaining = left()
    val size = turnedSize(width, height, turn.degrees, remaining)
    val placed = measurable.measure(Constraints.fixed(size.width, size.height))
    layout(width, height) {
        placed.placeWithLayer((width - size.width) / 2, (height - size.height) / 2) { rotationZ = turn.degrees * remaining }
    }
}
