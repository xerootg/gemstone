package io.github.xerootg.gemstone.motion

import androidx.compose.animation.core.Easing
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toSize
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.util.lerp
import io.github.xerootg.gemstone.ui.LocalGemUnit
import kotlin.math.pow

/**
 * Where a part is when it is fully away from its resting place: an offset in units, a push in
 * depth, an extra scale, and how opaque it is there. Most parts are transparent when away; some
 * fall back without fading ([opacity] 1), and some come back from part of the way ([opacity] 0.4).
 */
data class Away(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
    val scale: Float = 1f,
    val opacity: Float = 0f,
)

/**
 * One part's move in one phase: from [away] to rest when arriving, from rest to [away] when
 * leaving. [delay] and [frames] place the move inside the phase, counted in frames; with no
 * [frames] it runs to the end of the phase, and zero frames makes it a jump. An [early] move is
 * timed from the start of the whole transition rather than from this screen's own part, so on a
 * return that keeps the screen hidden for a while it runs during that wait instead of after it.
 */
data class Move(
    val away: Away,
    val easing: Easing = Settle.Standard,
    val delay: Int = 0,
    val frames: Int? = null,
    val early: Boolean = false,
) {
    companion object {
        /** Gone the moment the phase starts. */
        val Vanish = Move(Away(), frames = 0)

        /** Hidden until the phase is over, then simply there. */
        val AtEnd = Move(Away(), delay = Int.MAX_VALUE, frames = 0)
    }
}

/** A part's moves for each kind of transition; a missing one means the part stays still. */
data class Moves(
    val enterForward: Move? = null,
    val exitForward: Move? = null,
    val enterBack: Move? = null,
    val exitBack: Move? = null,
) {
    /** The same moves, but holding still while the user goes deeper. */
    fun stillLeavingForward(): Moves = copy(exitForward = null)

    /** The move for [phase], or null where the part holds still. */
    fun of(phase: Phase): Move? = when (phase) {
        Phase.Idle -> null
        Phase.EnterForward -> enterForward
        Phase.ExitForward -> exitForward
        Phase.EnterBack -> enterBack
        Phase.ExitBack -> exitBack
    }
}

/** Where a part is drawn at one moment of a move: offset in units, depth, drawn scale and opacity. */
data class Placement(val x: Float, val y: Float, val z: Float, val scale: Float, val alpha: Float)

/**
 * The one depth model every move in depth is drawn with. Distance is what moves: a part [t] of
 * the way from rest (0) to [Away] (1) is pushed back by that share of the away depth, and its
 * drawn scale follows from that depth through the viewing distance. So a part rushing toward the
 * viewer grows slowly at first and swells as it nears the glass, and one falling away shrinks
 * quickly, then slowly. A part's own extra scale grows by the same share in proportion, and its
 * offset and opacity by the same share in a straight line.
 */
object Depth {
    fun at(away: Away, t: Float): Placement {
        val z = away.z * t
        return Placement(
            x = away.x * t,
            y = away.y * t,
            z = z,
            scale = away.scale.pow(t) * GemMotion.depthScale(z),
            alpha = lerp(1f, away.opacity, t),
        )
    }
}

/**
 * The one viewing distance: the depth model, the screen turning as a card and a page turning
 * over are all seen from it, so they share one vanishing point at the middle of the screen.
 */
object Perspective {
    /**
     * The layer camera distance for the viewing distance, given the screen's width in pixels.
     * The platform counts camera distance in units of 72 pixels.
     */
    fun cameraDistance(screenWidthPx: Float): Float = canvasPx(GemMotion.ViewingDistance, screenWidthPx) / 72f
}

private class Bounds(var rect: Rect = Rect.Zero)

/**
 * Moves a part of a screen in depth during transitions, each part on its own timing. Depth
 * scales about the centre of the screen, not the part's own centre, so a part pushed back also
 * drifts toward the middle as it would in perspective, and while the screen is turned it shifts
 * across it by its depth. While the screen waits hidden on a return, every part not moving early
 * stays hidden with it. A part that cannot be seen cannot be used either: a tap on a row nobody
 * can see yet must not open a page.
 *
 * A part that also moves for itself (home's menu stepping back behind the quick list, say)
 * passes that as [inner], drawn inside the move. The block on a hidden part's input sits inside
 * both and takes only the touches the part's own content would take where it is drawn (see
 * [ignoreInputWhereDrawn]), never a blank stretch of its box or a part beside it: taps on what
 * is visible next to a hidden part still land.
 */
fun Modifier.gemMotion(moves: Moves, inner: Modifier = Modifier): Modifier = gemMotion({ moves }, inner)

/**
 * As [gemMotion], with the moves read as the part is drawn, so they may follow what is on show
 * (the section in view, say) without composing again.
 */
fun Modifier.gemMotion(moves: () -> Moves, inner: Modifier = Modifier): Modifier = composed {
    val transition = LocalTransition.current
    val tilt = LocalTilt.current
    // A part on a fitted canvas (a turned or short screen) moves in that canvas's units, which are
    // smaller than the screen's, so it drifts as far as its own size says; elsewhere a unit is a
    // 272nd of the screen's width.
    val canvasUnit = LocalGemUnit.current?.let { with(LocalDensity.current) { it.toPx() } }
    // Not state: the layer reads it while drawing, and layout always runs before that.
    val bounds = remember { Bounds() }
    val currentMoves by rememberUpdatedState(moves)
    // Derived, so the part composes again only when it turns invisible or visible, not each frame.
    val hidden by remember(transition) { derivedStateOf { currentMoves().hiddenIn(transition) } }
    onGloballyPositioned { bounds.rect = Rect(it.positionInRoot(), it.size.toSize()) }
        .graphicsLayer {
            val at = moves().placement(transition) ?: return@graphicsLayer
            scaleX = at.scale
            scaleY = at.scale
            val across = canvasUnit?.let { it * 272f } ?: transition.screenWidthPx
            translationX = units(at.x, across)
            translationY = units(at.y, across)
            alpha = at.alpha
            // The turn is the whole screen's, seen from a camera set by the screen's width, so the
            // shift it gives a part in depth is in the screen's units, not the fitted canvas's.
            turnInDepth(tilt, at.z, transition.screenWidthPx)
            val rect = bounds.rect
            if (rect.width > 0f && rect.height > 0f) {
                transformOrigin = TransformOrigin(
                    (transition.screenWidthPx / 2f - rect.left) / rect.width,
                    (transition.screenHeightPx / 2f - rect.top) / rect.height,
                )
            }
        }
        .then(inner)
        .then(if (hidden) Modifier.unreachable() else Modifier)
        .ignoreInputWhereDrawn { hidden }
}

/**
 * Where a part with these moves is at this moment of [transition], or null while it holds still
 * at rest. While its screen waits hidden on a return, a part not moving early is hidden with it.
 */
internal fun Moves.placement(transition: TransitionScope): Placement? {
    val move = of(transition.phase)
    if (move?.early != true && transition.waiting()) return Hidden
    if (move == null) return null
    val local = if (move.early) {
        moveProgress(transition.runProgress(), transition.runMillis, move)
    } else {
        moveProgress(transition.progress(), transition.phaseMillis, move)
    }
    val eased = move.easing.transform(local)
    val arriving = transition.phase == Phase.EnterForward || transition.phase == Phase.EnterBack
    // 0 at rest, 1 fully away.
    return Depth.at(move.away, if (arriving) 1f - eased else eased)
}

private val Hidden = Placement(0f, 0f, 0f, 1f, 0f)

/**
 * Whether a part with these moves is fully transparent at this moment of [transition]: waiting
 * hidden on a return, or held back by a delay before it starts.
 */
internal fun Moves.hiddenIn(transition: TransitionScope): Boolean = placement(transition)?.alpha == 0f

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
