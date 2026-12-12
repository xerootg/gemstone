package io.github.xerootg.gemstone.motion

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import kotlin.math.abs
import kotlin.math.sign

/**
 * How a twist page changes section, whatever started the change: a tap on a name, a fling of the
 * strip, or a pull on the content let go far or fast enough. It is always the one timed move:
 * the old section slides [Slide] units toward the side it leaves by and fades while the new one
 * comes the same way in from the other side, over [change], fast start and long settle.
 *
 * A section whose content should hold back as it arrives from the right (a grid of covers, say)
 * gives a slow-start [enterFromRight]; it is used only in a timed change, so content dragged by
 * the strip follows the finger directly. A change cut short part way (the strip grabbed) hands
 * that section over to the change's own curve gradually rather than all at once.
 */
data class SectionMoves(val enterFromRight: Easing = Ease) {
    /**
     * Where content [away] sections from the place in view is drawn, as an offset in units and an
     * opacity. [entering] is true for the section a timed change moving on is bringing in from
     * the right, whose way in follows [enterFromRight] in place of the change's own curve.
     * [cutAt] is where that section stood, in sections from the place in view, when its change
     * was cut short: from there on it is drawn on a straight run from where it was shown then to
     * fully in view one way and fully out the other, so it never jumps between the curves.
     */
    fun at(away: Float, entering: Boolean = false, cutAt: Float? = null): SectionPlacement {
        val inView = 1f - abs(away).coerceIn(0f, 1f)
        val shown = if (entering && away > 0f && enterFromRight != Ease) arriving(inView, cutAt) else inView
        return SectionPlacement(x = away.sign * (1f - shown) * Slide, alpha = shown)
    }

    // The change runs the pages on [Ease]; undoing that recovers its clock for another curve.
    private fun onOwnCurve(inView: Float): Float = enterFromRight.transform(Ease.inverse(inView))

    private fun arriving(inView: Float, cutAt: Float?): Float {
        val cut = cutAt?.let { 1f - it }?.takeIf { it > 0f && it < 1f } ?: return onOwnCurve(inView)
        val then = onOwnCurve(cut)
        val shown = if (inView <= cut) inView / cut * then else then + (inView - cut) / (1f - cut) * (1f - then)
        return shown.coerceIn(0f, 1f)
    }

    companion object {
        /** How far section content slides as the section changes, in units. */
        const val Slide = 80f

        /** The change's curve: fast start, long settle. */
        val Ease = Settle.Soft

        /** Every section of most twists. */
        val Standard = SectionMoves()

        /** Content that starts slowly as it arrives from the right. */
        val SlowStart = SectionMoves(enterFromRight = Accel(50))

        /** The one timed section change. */
        fun <T> change(): TweenSpec<T> = tween(GemMotion.SectionChange, easing = Ease)
    }
}

/** Section content's offset in units across the screen, and its opacity, during a change of section. */
data class SectionPlacement(val x: Float, val alpha: Float)

/**
 * The content in view under a finger. It gives way like the end of a list, on [RubberBand]'s
 * curve toward [Reach], and no neighbour shows; let go past [Break] units, or at least as fast
 * as a flick of the strip, it changes section with the timed move, otherwise it settles back.
 */
object SectionPull {
    /** The furthest content follows a pull: as far as a section change slides it, in units. */
    const val Reach = SectionMoves.Slide

    /** How far content must stand out when let go to change section, in units. */
    const val Break = 20f

    /**
     * Which way letting go with the content [shown] pixels off its place, the finger moving at
     * [velocity] pixels a second, changes section: 1 on to the next (the finger moving left), -1
     * back, 0 to settle. [breakPx] is [Break] in pixels and [fling] the strip's flick speed; a
     * flick back against a pull calls it off, however far the pull went.
     */
    fun step(shown: Float, velocity: Float, breakPx: Float, fling: Float): Int {
        if (breakPx <= 0f) return 0
        // A pull at or past the break counts as exactly one step out, so a flick back from any
        // length of pull lands on the section it started from rather than going on.
        val position = (-shown / breakPx).coerceIn(-1f, 1f)
        return GemRelease.target(position, -velocity, fling, reach = 1f).coerceIn(-1, 1)
    }
}
