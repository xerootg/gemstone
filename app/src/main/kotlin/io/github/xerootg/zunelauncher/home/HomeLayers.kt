package io.github.xerootg.zunelauncher.home

import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.util.lerp
import io.github.xerootg.zunelauncher.motion.canvasPx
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

    /** The menu's scale for [reveal]. */
    fun menuScale(reveal: Float): Float = lerp(1f, MenuBackScale, reveal)

    /** How far right the menu has moved for [reveal]. */
    fun menuShift(reveal: Float): Float = lerp(0f, MenuBackShift, reveal)

    /** The quick list's scale for [reveal]. */
    fun quickScale(reveal: Float): Float = lerp(QuickBackScale, QuickFrontScale, reveal)

    /** How far the quick list's left edge is from the screen's, for [reveal]. */
    fun quickLeft(reveal: Float): Float = lerp(QuickBackLeft, QuickFrontLeft, reveal)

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
