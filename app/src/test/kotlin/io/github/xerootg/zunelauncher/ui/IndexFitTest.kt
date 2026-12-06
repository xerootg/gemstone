package io.github.xerootg.zunelauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IndexFitTest {
    private val full = 16f

    /** How tall a letter of [sp] stands, in units. */
    private fun units(sp: Float) = sp * TypeRule.UnitsPerSp

    @Test
    fun aTallListDrawsEveryLetterAtFullSize() {
        val cell = IndexFit.cell(height = 400f, inset = 3f)
        assertEquals(1, IndexFit.step(cell))
        assertEquals(full, IndexFit.letterSp(cell, full), 0f)
        assertTrue(units(full) <= cell)
    }

    @Test
    fun aShortListShrinksTheLettersToTheirShares() {
        // A split-screen list about 150 units tall.
        val cell = IndexFit.cell(height = 150f, inset = 3f)
        assertEquals(1, IndexFit.step(cell))
        assertEquals(cell, units(IndexFit.letterSp(cell, full)), 0.001f)
        assertTrue(units(IndexFit.letterSp(cell, full)) >= IndexFit.FloorUnits)
    }

    @Test
    fun belowTheFloorEveryOtherLetterIsDrawnWithTwoShares() {
        // A landscape list about 100 units tall: shares under 4 units.
        val cell = IndexFit.cell(height = 100f, inset = 3f)
        assertEquals(2, IndexFit.step(cell))
        assertEquals(2 * cell, units(IndexFit.letterSp(cell, full)), 0.001f)
        // The first and last letters are both drawn, the ones between alternate.
        assertTrue(IndexFit.drawn(0, cell))
        assertTrue(!IndexFit.drawn(1, cell))
        assertTrue(IndexFit.drawn(IndexLetters.lastIndex, cell))
    }

    @Test
    fun aDrawnLetterNeverDropsBelowTheFloorOrOutgrowsItsRoom() {
        var height = 2f
        while (height < 600f) {
            val cell = IndexFit.cell(height, inset = 3f)
            if (cell > 0f) {
                val step = IndexFit.step(cell)
                val letter = units(IndexFit.letterSp(cell, full))
                assertTrue("at $height", letter <= cell * step + 0.001f)
                if (step < IndexLetters.length) assertTrue("at $height", letter >= IndexFit.FloorUnits - 0.001f || letter == units(full))
            }
            height += 1f
        }
    }

    @Test
    fun noRoomDrawsOnlyTheFirstLetter() {
        val cell = IndexFit.cell(height = 4f, inset = 3f)
        assertEquals(0f, cell, 0f)
        assertEquals(IndexLetters.length, IndexFit.step(cell))
        assertTrue(IndexFit.drawn(0, cell))
    }
}
