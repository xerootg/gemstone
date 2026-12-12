package io.github.xerootg.gemstone.motion

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.truncate

// What happens at the end of anything that moves under a finger, and how a let-go move finishes.
// Every edge in the launcher gives way on the same curve and every release follows the same rule,
// so a list, the pictures and the cover all feel like one material.

/**
 * The give past an edge. Content pulled beyond its end follows the finger at half its travel at
 * first and ever more stiffly after, toward a limit it never reaches.
 */
object RubberBand {
    /** How far content moves for the first bit of a pull, as a share of the finger's travel. */
    const val Gain = 0.5f

    /** The furthest a list can be pulled past its end, as a share of its own length. */
    const val ListReach = 0.125f

    /**
     * How far content stands past its edge when the finger has gone [pull] beyond it, never
     * reaching [limit]. Odd in [pull], so it gives the same either way.
     */
    fun offset(pull: Float, limit: Float): Float {
        if (limit <= 0f) return 0f
        return pull.sign * limit * (1f - exp(-abs(pull) * Gain / limit))
    }

    /** The finger travel that stands content [offset] past its edge: the inverse of [offset]. */
    fun pull(offset: Float, limit: Float): Float {
        if (limit <= 0f) return 0f
        // Just short of the limit, so content caught at its very furthest stays finite.
        val share = (abs(offset) / limit).coerceAtMost(0.999f)
        return -offset.sign * limit / Gain * ln(1f - share)
    }
}

/**
 * How a let-go drag finishes. Moving on, it runs out what is left at the pace of a whole step,
 * so a release late in the move lands at once and one early in it takes the full time; staying,
 * it returns on the soft settle. Positions and speeds count toward the next item as positive.
 */
object GemRelease {
    /** A let-go move at least this fast, in canvas units a second, carries on to the next item. */
    const val FlingUnits = 264f

    /** A whole step, one item to the next, in frames. */
    const val StepFrames = 19

    /**
     * Where a drag let go at [position] (in steps) moving at [velocity] comes to rest. Past
     * [fling] it goes on to the next whole step its way, even from exactly on one, and a flick
     * back against a drag calls it off; slower, it goes on once it is more than [reach] of a step
     * out from the step nearer zero, and otherwise back.
     */
    fun target(position: Float, velocity: Float, fling: Float, reach: Float = 0.5f): Int = when {
        velocity > fling -> floor(position).toInt() + 1
        velocity < -fling -> ceil(position).toInt() - 1
        else -> {
            val from = truncate(position)
            val out = position - from
            from.toInt() + if (abs(out) > reach) out.sign.toInt() else 0
        }
    }

    /**
     * How long running out the [remaining] share of a step takes, at the pace of a whole step of
     * [stepFrames], and never less than [floorFrames], so a sliver left still reads as a move.
     */
    fun finishMillis(remaining: Float, stepFrames: Int = StepFrames, floorFrames: Int = 0): Int =
        maxOf((abs(remaining).coerceAtMost(1f) * GemMotion.frames(stepFrames)).roundToInt(), GemMotion.frames(floorFrames))

    /**
     * Running out [remaining] of a step; even paced unless [easing] says otherwise. A move with a
     * step of its own passes [stepFrames] and [floorFrames], as for [finishMillis].
     */
    fun <T> finish(remaining: Float, easing: Easing = LinearEasing, stepFrames: Int = StepFrames, floorFrames: Int = 0): TweenSpec<T> =
        tween(finishMillis(remaining, stepFrames, floorFrames), easing = easing)

    /** Going back where the drag began. */
    fun <T> settle(): TweenSpec<T> = tween(GemMotion.frames(StepFrames), easing = Settle.Soft)
}

/**
 * The launcher's overscroll, provided once at the root so every list, grid, scrolling column and
 * pager takes it. Past an edge the content moves as one rigid sheet on the [RubberBand] curve and
 * is never stretched, scaled or lit; let go, it eases back about as quickly as going back a page.
 * Every instance is the same factory, so providing a new one never makes scrollers start over.
 */
class GemOverscrollFactory : OverscrollFactory {
    override fun createOverscrollEffect(): OverscrollEffect = EdgeEffect()

    override fun equals(other: Any?): Boolean = other is GemOverscrollFactory

    override fun hashCode(): Int = GemOverscrollFactory::class.hashCode()
}

/**
 * How far [this] effect holds its content past an edge, in pixels: for a part drawn beside the
 * content that must stay level with it.
 */
fun OverscrollEffect?.edgeOffset(): Offset = (this as? EdgeEffect)?.offset ?: Offset.Zero

/**
 * One scroller's edge. Only a finger's drag pulls: what the scroller cannot take of it is first
 * offered to whatever encloses it (a pull-down reads it there), and what that leaves becomes the
 * pull, so those hear the same leftover as with no edge at all. A fling reaching the end stops.
 */
internal class EdgeEffect : OverscrollEffect {
    /** How far the content stands past its edge, in pixels. */
    var offset by mutableStateOf(Offset.Zero)
        private set

    /** The scroller's own size, which sets how far it can be pulled. */
    internal var viewport = IntSize.Zero

    private var returning: Job? = null

    private val edgeNode = EdgeNode(this)

    override val node: DelegatableNode get() = edgeNode

    override val isInProgress: Boolean get() = offset != Offset.Zero

    override fun applyToScroll(
        delta: Offset,
        source: NestedScrollSource,
        performScroll: (Offset) -> Offset,
    ): Offset {
        if (source != NestedScrollSource.UserInput) return performScroll(delta)
        // A finger catches content on its way back where it is.
        returning?.cancel()
        returning = null
        // A drag back toward the content first undoes the pull, then scrolls with what is left.
        val (relaxX, pullX) = relax(delta.x, offset.x, viewport.width)
        val (relaxY, pullY) = relax(delta.y, offset.y, viewport.height)
        val relaxed = Offset(relaxX, relaxY)
        val rest = delta - relaxed
        // Called even with nothing left, as every scroll must pass through it once.
        val left = rest - performScroll(rest)
        offset = Offset(
            RubberBand.offset(pullX + left.x, limitOf(viewport.width)),
            RubberBand.offset(pullY + left.y, limitOf(viewport.height)),
        )
        // The pull takes whatever was left over, so nothing reports it as unused.
        return relaxed + rest
    }

    /** What of [delta] undoes a pull standing at [shown], and the finger travel of the pull after it. */
    private fun relax(delta: Float, shown: Float, size: Int): Pair<Float, Float> {
        val pull = RubberBand.pull(shown, limitOf(size))
        if (pull == 0f || delta == 0f || delta.sign == pull.sign) return 0f to pull
        val taken = if (abs(delta) < abs(pull)) delta else -pull
        return taken to pull + taken
    }

    override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) {
        // The return runs on the content's own scope rather than the fling's, so the release is
        // handed on at once instead of after the return. A wheel or trackpad arrives here too
        // once its turning stops.
        if (offset != Offset.Zero) {
            if (edgeNode.isAttached) returning = edgeNode.coroutineScope.launch { ease() } else offset = Offset.Zero
        }
        // Handed on even into the edge, so an enclosing pull-down hears the release.
        performFling(velocity)
    }

    /** Back to the edge: fast start, long settle, as quick as going back a page, no overshoot. */
    private suspend fun ease() {
        val from = offset
        animate(1f, 0f, animationSpec = tween(GemMotion.Back, easing = Settle.Standard)) { left, _ -> offset = from * left }
    }

    private fun limitOf(size: Int): Float = size * RubberBand.ListReach
}

/** Moves the content by its edge's offset as it is placed: a translation and nothing else. */
private class EdgeNode(private val edge: EdgeEffect) : Modifier.Node(), LayoutModifierNode {
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        edge.viewport = IntSize(placeable.width, placeable.height)
        return layout(placeable.width, placeable.height) {
            // Read in the layer, so a moving edge redraws the content without measuring it again.
            placeable.placeWithLayer(0, 0) {
                translationX = edge.offset.x
                translationY = edge.offset.y
            }
        }
    }
}

/**
 * A pager's release on the launcher's rule: a flick past [fling] (pixels a second) goes on to
 * the next page its way, a slower release to the nearer page. Moving on, the page decelerates
 * into place over what is left of a whole step's time; staying, it settles back softly.
 */
fun gemSnapFling(pager: PagerState, fling: Float): TargetedFlingBehavior = PagerRelease(pager, fling)

private class PagerRelease(private val pager: PagerState, private val fling: Float) : TargetedFlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float, onRemainingDistanceUpdated: (Float) -> Unit): Float {
        val stride = (pager.layoutInfo.pageSize + pager.layoutInfo.pageSpacing).toFloat()
        if (stride <= 0f || pager.pageCount == 0) return initialVelocity
        val position = pager.currentPage + pager.currentPageOffsetFraction
        val target = GemRelease.target(position, initialVelocity, fling).coerceIn(0, pager.pageCount - 1)
        val distance = (target - position) * stride
        // Already in place (a touch that never moved, or a pull past the first or last page):
        // nothing to run, so the pager is still at once and the next tap is a tap.
        if (abs(distance) < 0.5f) {
            scrollBy(distance)
            return 0f
        }
        val spec: TweenSpec<Float> =
            if (target == pager.settledPage) GemRelease.settle() else GemRelease.finish(target - position, Settle.Standard)
        var moved = 0f
        onRemainingDistanceUpdated(distance)
        animate(0f, distance, animationSpec = spec) { value, _ ->
            moved += scrollBy(value - moved)
            onRemainingDistanceUpdated(distance - moved)
        }
        return 0f
    }
}
