package io.github.xerootg.gemstone.home

import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.util.lerp
import io.github.xerootg.gemstone.motion.GemMotion
import io.github.xerootg.gemstone.motion.GemRelease
import io.github.xerootg.gemstone.motion.canvasPx
import kotlin.math.roundToInt

/**
 * Where home's two layers stand for a reveal of 0 (the menu in front) to 1 (the quick list in
 * front), as plain numbers so they can be checked without a screen. Lengths are canvas units
 * unless they say otherwise; scales and shares are plain fractions.
 *
 * Neither layer is ever quite at full size while the other is in front: the one behind shrinks to
 * fit beside it and sits a little back in depth, which draws it slightly smaller again, and the
 * quick list in front also rests a touch behind the glass.
 */
object HomeLayers {
    /** The menu at the back: its scale about its left middle, and how far right it moves. */
    const val MenuBackScale = 0.446f
    const val MenuBackShift = 184.2f

    /** The width of the quick list's rows: 164 units of content, with a row's 8 to either side. */
    const val QuickWidth = 180f

    /** The quick list's scale at the back and in front, about its top left. */
    const val QuickBackScale = 0.283f
    const val QuickFrontScale = 0.94f

    /** Where the quick list's rows start from the screen's left edge, at the back and in front. */
    const val QuickBackLeft = 4.7f
    const val QuickFrontLeft = 28.5f

    /**
     * Where the quick list's window starts down the screen at the back, as a share of its height:
     * the strip shows it from there to the foot, its top edge fading in over [FadeUnits] of the screen.
     */
    const val WindowTop = 0.28f
    const val FadeUnits = 74f

    /**
     * How far below its window's top the quick list's first heading starts at the back, in screen
     * units: past most of the fade, so the list starts clear and fades only as it scrolls up.
     */
    const val BackContentTop = 55f

    /** How opaque the layer at the back is. */
    const val BackAlpha = 0.6f

    /**
     * Where each layer's scale pivots across the switch, in units right of its own left edge.
     * The menu's pivot starts left of it, in front, and comes to its edge at the back; the quick
     * list's starts at its edge, at the back, and moves right of it in front. A pivot that moves
     * while the layer scales bends the layer's path: the quick list bows out to the right on the
     * way and the menu trails going back and leads coming forward, so the two pass closer at
     * the middle, as things passing in depth do.
     */
    const val MenuPivotFront = -100f
    const val MenuPivotBack = 0f
    const val QuickPivotBack = 0f
    const val QuickPivotFront = 100f

    /** The least time a switch finishing from near its end takes, in frames, so the last of it still reads as a move. */
    const val SwitchFloorFrames = 6

    /** The menu's scale for [reveal]. */
    fun menuScale(reveal: Float): Float = lerp(1f, MenuBackScale, reveal)

    /** How far right the menu has moved for [reveal]. */
    fun menuShift(reveal: Float): Float = lerp(0f, MenuBackShift, reveal) + bend(reveal, MenuPivotFront, MenuPivotBack, ::menuScale)

    /** The quick list's scale for [reveal]. */
    fun quickScale(reveal: Float): Float = lerp(QuickBackScale, QuickFrontScale, reveal)

    /** How far the quick list's left edge is from the screen's, for [reveal]. */
    fun quickLeft(reveal: Float): Float = lerp(QuickBackLeft, QuickFrontLeft, reveal) + bend(reveal, QuickPivotBack, QuickPivotFront, ::quickScale)

    /**
     * How far a layer scaled by [scale] about a pivot moving from [from] (reveal 0) to [to]
     * (reveal 1) stands off its straight path for [reveal]: the pivot's own shift, pivot times
     * one less the scale, less the straight line between its values at the two ends. The ends
     * stay where they are; only the way between them bends.
     */
    private fun bend(reveal: Float, from: Float, to: Float, scale: (Float) -> Float): Float {
        fun shift(at: Float) = lerp(from, to, at) * (1f - scale(at))
        return shift(reveal) - lerp(shift(0f), shift(1f), reveal)
    }

    /**
     * How tall the menu's scrolling window is laid out for [reveal] on a screen [height] tall,
     * before its scale: the screen's height over the scale, so once shrunk at the back it still
     * reaches from its top past the foot of the screen; any unit.
     */
    fun menuViewport(reveal: Float, height: Float): Float = height / menuScale(reveal)

    /** How long the switch takes to run out from [from] to [to]: its share of a whole switch, never under the floor. */
    fun switchMillis(from: Float, to: Float): Int = GemRelease.finishMillis(to - from, GemMotion.HomeSwitchFrames, SwitchFloorFrames)

    /** How far down a screen [height] tall the quick list's top stands for [reveal]; any unit. */
    fun quickTop(reveal: Float, height: Float): Float = lerp(WindowTop * height, 0f, reveal)

    /**
     * How tall the quick list is laid out, before its scale, so that once scaled it runs from its
     * top for [reveal] to the foot of a screen [height] tall; any unit.
     */
    fun quickHeight(reveal: Float, height: Float): Float = (height - quickTop(reveal, height)) / quickScale(reveal)

    /**
     * What the quick list is measured with on a screen [screenWidthPx] by [screenHeightPx] for
     * [reveal]: exactly its rows' width and [quickHeight], from the screen's size alone, never
     * from whatever room the node around it is offered, which may be unbounded. Sizes too large to
     * represent are cut down, keeping the width, rather than failing to measure.
     */
    fun quickConstraints(reveal: Float, screenWidthPx: Float, screenHeightPx: Float): Constraints {
        val width = whole(canvasPx(QuickWidth, screenWidthPx))
        val height = whole(quickHeight(reveal, screenHeightPx))
        return Constraints.fitPrioritizingWidth(width, width, height, height)
    }

    // A length in whole pixels, never negative and never the unbounded marker.
    private fun whole(px: Float): Int =
        if (px.isNaN()) 0 else px.coerceIn(0f, (Constraints.Infinity - 1).toFloat()).roundToInt().coerceAtMost(Constraints.Infinity - 1)

    /**
     * The blank space above the quick list's first entry, before its scale, for [reveal]: [front]
     * when it is in front, and at the back as much as puts the first entry [BackContentTop] below
     * the window's top.
     */
    fun quickContentTop(reveal: Float, front: Float): Float = lerp(BackContentTop / QuickBackScale, front, reveal)
}
