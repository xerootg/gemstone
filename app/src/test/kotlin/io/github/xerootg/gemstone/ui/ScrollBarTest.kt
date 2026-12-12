package io.github.xerootg.gemstone.ui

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

    /** The laid-out items of a list with these heights scrolled [scroll] down a [view]-tall view. */
    private fun shown(heights: List<Int>, view: Int, scroll: Int): List<ListSpan> {
        var top = 0
        val out = ArrayList<ListSpan>()
        heights.forEachIndexed { i, h ->
            // As a lazy list does, an item is laid out while any of it, or its place, is in view.
            if (top + h > scroll && top < scroll + view || (h == 0 && top >= scroll && top < scroll + view)) out += ListSpan(i, top - scroll, h)
            top += h
        }
        return out
    }

    @Test
    fun anItemWithNoHeightDoesNotMakeTheBarStep() {
        // Rows with empty slots among them, and one leading the list.
        val heights = listOf(0, 64, 64, 0, 64, 64, 64, 0, 64, 64, 64, 64, 64, 64)
        val view = 200
        val end = heights.sum() - view
        val flat = HashSet<Int>()
        fun barAt(scroll: Int): Float? {
            val items = shown(heights, view, scroll)
            for (it in items) if (it.size == 0) flat += it.index
            if (scroll == 0) return 0f
            if (scroll == end) return 1f
            val (above, below) = hiddenItems(items, heights.size, 0, view, flat)!!
            return listScrollFraction(above, below)
        }
        // Going down the first time, a slot not yet seen counts as an item until it comes into
        // view, so the bar may move on early then, but it never steps back.
        var before = 0f
        for (scroll in 0..end) {
            val now = barAt(scroll)!!
            assertTrue("stepped back at $scroll: $before to $now", now >= before)
            before = now
        }
        // Coming back up, every slot is known: the bar moves smoothly all the way to the top.
        for (scroll in end downTo 0) {
            val now = barAt(scroll)!!
            assertTrue("stepped back at $scroll: $before to $now", now <= before)
            assertTrue("jumped at $scroll: $before to $now", before - now < 0.03f)
            before = now
        }
    }

    @Test
    fun nothingButEmptySlotsInViewGivesNoPlace() {
        assertEquals(null, hiddenItems(listOf(ListSpan(3, 10, 0)), 8, 0, 100, setOf(3)))
    }

    @Test
    fun aGridsBarMovesEvenlyAsARowLeavesTheTop() {
        // Three tiles a row, 100 tall, 30 tiles; a 250-tall view scrolled by [y].
        fun fraction(y: Int): Float {
            val shown = (0 until 30).map { ListSpan(it, (it / 3) * 100 - y, 100) }.filter { it.offset + it.size > 0 && it.offset < 250 }
            val (above, below) = hiddenTiles(shown, 30, 0, 250)!!
            return listScrollFraction(above, below)
        }
        // Each pixel of scroll moves the bar by about the same step, across a row leaving the top.
        val steps = (95..105).map { fraction(it + 1) - fraction(it) }
        for (step in steps) assertEquals(steps.first(), step, 0.0005f)
        assertTrue(fraction(101) > fraction(99))
    }

    @Test
    fun aGridsCutRowsCountForEveryTileInThem() {
        // The top row half gone and the row at the foot half shown, three tiles each.
        val shown = (3 until 12).map { ListSpan(it, (it / 3 - 1) * 100 - 50, 100) }
        val (above, below) = hiddenTiles(shown, 30, 0, 200)!!
        assertEquals(3f + 1.5f, above, 0.001f)
        assertEquals(18f + 1.5f, below, 0.001f)
    }
}
