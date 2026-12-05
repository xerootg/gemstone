package io.github.xerootg.zunelauncher.motion

import androidx.compose.animation.core.Easing
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toSize
import androidx.compose.runtime.remember
import androidx.compose.ui.util.lerp

/**
 * Where a part is when it is fully away from its resting place: an offset in units, a push in
 * depth, an extra scale, and whether it is transparent there. Some parts fall back without
 * fading, so [fade] can be turned off.
 */
data class Away(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
    val scale: Float = 1f,
    val fade: Boolean = true,
)

/**
 * One part's move in one phase: from [away] to rest when arriving, from rest to [away] when
 * leaving. [delay] and [frames] place the move inside the phase, counted in frames; with no
 * [frames] it runs to the end of the phase, and zero frames makes it a jump.
 */
class Move(val away: Away, val easing: Easing = Settle.Standard, val delay: Int = 0, val frames: Int? = null) {
    companion object {
        /** Gone the moment the phase starts. */
        val Vanish = Move(Away(), frames = 0)

        /** Hidden until the phase is over, then simply there. */
        val AtEnd = Move(Away(), delay = Int.MAX_VALUE, frames = 0)
    }
}

/** A part's moves for each kind of transition; a missing one means the part stays still. */
class Moves(
    val enterForward: Move? = null,
    val exitForward: Move? = null,
    val enterBack: Move? = null,
    val exitBack: Move? = null,
) {
    companion object {
        /**
         * The usual move of a block on a page whose blocks move on their own: in from behind,
         * out toward the viewer, back by dropping away, and returning from in front.
         */
        val Content = Moves(
            enterForward = Move(Away(z = 300f)),
            exitForward = Move(Away(z = -300f), Settle.Soft),
            enterBack = Move(Away(z = -200f), Settle.Soft),
            exitBack = Move(Away(z = 200f)),
        )
    }
}

private class Bounds(var rect: Rect = Rect.Zero)

/**
 * Moves a part of a screen in depth during transitions, each part on its own timing. Depth
 * scales about the centre of the screen, not the part's own centre, so a part pushed back also
 * drifts toward the middle as it would in perspective, and while the screen is turned it shifts
 * across it by its depth.
 */
fun Modifier.zuneMotion(moves: Moves): Modifier = composed {
    val transition = LocalTransition.current
    val tilt = LocalTilt.current
    // Not state: the layer reads it while drawing, and layout always runs before that.
    val bounds = remember { Bounds() }
    onGloballyPositioned { bounds.rect = Rect(it.positionInRoot(), it.size.toSize()) }
        .graphicsLayer {
            val move = when (transition.phase) {
                Phase.Idle -> null
                Phase.EnterForward -> moves.enterForward
                Phase.ExitForward -> moves.exitForward
                Phase.EnterBack -> moves.enterBack
                Phase.ExitBack -> moves.exitBack
            } ?: return@graphicsLayer
            val arriving = transition.phase == Phase.EnterForward || transition.phase == Phase.EnterBack
            val local = moveProgress(transition.progress(), transition.phaseMillis, move)
            val eased = move.easing.transform(local)
            // 0 at rest, 1 fully away.
            val t = if (arriving) 1f - eased else eased
            val away = move.away
            val scale = lerp(1f, away.scale * ZuneMotion.depthScale(away.z), t)
            scaleX = scale
            scaleY = scale
            translationX = units(away.x, transition.screenWidthPx) * t
            translationY = units(away.y, transition.screenWidthPx) * t
            if (away.fade) alpha = 1f - t
            // The depth the eased scale draws at, leaving out the part's own extra scale.
            turnInDepth(tilt, ZuneMotion.depthOf(lerp(1f, ZuneMotion.depthScale(away.z), t)), transition.screenWidthPx)
            val rect = bounds.rect
            if (rect.width > 0f && rect.height > 0f) {
                transformOrigin = TransformOrigin(
                    (transition.screenWidthPx / 2f - rect.left) / rect.width,
                    (transition.screenHeightPx / 2f - rect.top) / rect.height,
                )
            }
        }
}

/** A move's own 0..1 progress, given the phase's progress and length. */
internal fun moveProgress(phaseProgress: Float, phaseMillis: Int, move: Move): Float {
    // Whatever rounding did to the frame count, every move is done when its phase is.
    if (phaseProgress >= 1f) return 1f
    val total = phaseMillis * 60f / 1000f
    val elapsed = phaseProgress * total
    val frames = move.frames?.toFloat() ?: (total - move.delay)
    // A jump: done once its moment comes.
    if (frames <= 0f) return if (elapsed >= move.delay) 1f else 0f
    return ((elapsed - move.delay) / frames).coerceIn(0f, 1f)
}
