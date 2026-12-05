package io.github.xerootg.zunelauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ScrollBarTest {
    @Test
    fun theBarStartsAtTheTopAndEndsAtTheFoot() {
        assertEquals(0f, listScrollFraction(first = 0, firstShown = 0f, visible = 8f, total = 40, atEnd = false), 0f)
        assertEquals(1f, listScrollFraction(first = 31, firstShown = 0.5f, visible = 8f, total = 40, atEnd = true), 0f)
    }

    @Test
    fun theBarMovesWithTheFirstItemInView() {
        assertEquals(0.5f, listScrollFraction(first = 16, firstShown = 0f, visible = 8f, total = 40, atEnd = false), 1e-6f)
        assertEquals(16.5f / 32f, listScrollFraction(first = 16, firstShown = 0.5f, visible = 8f, total = 40, atEnd = false), 1e-6f)
    }

    @Test
    fun theBarNeverLeavesItsTrack() {
        assertEquals(1f, listScrollFraction(first = 39, firstShown = 0.9f, visible = 8f, total = 40, atEnd = false), 0f)
        assertEquals(0f, listScrollFraction(first = 0, firstShown = 0f, visible = 3f, total = 2, atEnd = false), 0f)
    }

    @Test
    fun theBarNeverStepsBackWhileTheListMovesOn() {
        // A view 8.5 rows tall over 40 rows, scrolled across the moment one row leaves it.
        val before = listScrollFraction(first = 16, firstShown = 0.99f, visible = 8.5f, total = 40, atEnd = false)
        val after = listScrollFraction(first = 17, firstShown = 0f, visible = 8.5f, total = 40, atEnd = false)
        assertEquals(true, after > before)
    }
}
