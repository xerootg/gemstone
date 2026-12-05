package io.github.xerootg.zunelauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrollBarTest {
    /**
     * A list laid out top to bottom with these item heights, scrolled [scroll] down a view
     * [view] tall: how many items are hidden above and below, as the bar counts them.
     */
    private fun hidden(heights: List<Float>, view: Float, scroll: Float): Pair<Float, Float> {
        var top = 0f
        var above = 0f
        var below = 0f
        for (h in heights) {
            val bottom = top + h
            above += ((scroll - top).coerceIn(0f, h)) / h
            below += ((bottom - (scroll + view)).coerceIn(0f, h)) / h
            top = bottom
        }
        return above to below
    }

    private fun barAt(heights: List<Float>, view: Float, scroll: Float): Float {
        val (above, below) = hidden(heights, view, scroll)
        return listScrollFraction(above, below)
    }

    @Test
    fun theBarStartsAtTheTopAndEndsAtTheFoot() {
        assertEquals(0f, listScrollFraction(above = 0f, below = 12f), 0f)
        assertEquals(1f, listScrollFraction(above = 31.5f, below = 0f), 0f)
        assertEquals(0f, listScrollFraction(above = 0f, below = 0f), 0f)
    }

    @Test
    fun theBarStandsAtTheShareHiddenAbove() {
        assertEquals(0.5f, listScrollFraction(above = 16f, below = 16f), 1e-6f)
        assertEquals(0.25f, listScrollFraction(above = 4.5f, below = 13.5f), 1e-6f)
    }

    @Test
    fun aShortHeadingBeforeTallRowsDoesNotMakeTheBarJump() {
        // A toolbar, a heading and ten album rows under a 440-unit view.
        val heights = listOf(72f, 38f) + List(10) { 132f }
        val total = heights.sum()
        var before = barAt(heights, 440f, 0f)
        assertEquals(0f, before, 0f)
        var scroll = 0f
        while (scroll < total - 440f) {
            scroll = (scroll + 1f).coerceAtMost(total - 440f)
            val now = barAt(heights, 440f, scroll)
            assertTrue("stepped back at $scroll: $before to $now", now >= before)
            // Crossing from the heading to the first row is no leap either.
            assertTrue("jumped at $scroll: $before to $now", now - before < 0.02f)
            before = now
        }
        assertEquals(1f, before, 0f)
    }

    @Test
    fun theBarNeverStepsBackOverRowsOfMixedHeights() {
        val heights = listOf(85f, 38f) + List(30) { if (it % 3 == 0) 64f else 132f }
        val end = heights.sum() - 500f
        var before = 0f
        var scroll = 0f
        while (scroll < end) {
            scroll += 3f
            val now = barAt(heights, 500f, scroll.coerceAtMost(end))
            assertTrue(now >= before)
            before = now
        }
    }
}
