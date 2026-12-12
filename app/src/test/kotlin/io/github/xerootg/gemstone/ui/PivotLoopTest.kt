package io.github.xerootg.gemstone.ui

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The looping twist's arithmetic: sections across the lap's seam, the shortest way, the ends. */
class PivotLoopTest {
    @Test
    fun onPastTheLastSectionComesTheFirst() {
        val last = PivotLoop.start(4, 5)
        assertEquals(4, PivotLoop.sectionOf(last, 5))
        assertEquals(0, PivotLoop.sectionOf(last + 1, 5))
        assertEquals(1, PivotLoop.sectionOf(last + 2, 5))
    }

    @Test
    fun backPastTheFirstSectionComesTheLast() {
        val first = PivotLoop.start(0, 5)
        assertEquals(0, PivotLoop.sectionOf(first, 5))
        assertEquals(4, PivotLoop.sectionOf(first - 1, 5))
        assertEquals(3, PivotLoop.sectionOf(first - 2, 5))
    }

    @Test
    fun aTwistStartsInTheMiddleWithRoomBothWays() {
        val start = PivotLoop.start(2, 4)
        assertEquals(2, PivotLoop.sectionOf(start, 4))
        assertTrue(PivotLoop.nearMiddle(start, 4))
        assertTrue(start > 1000 && PivotLoop.pageCount(4) - start > 1000)
        assertFalse(PivotLoop.nearMiddle(0, 4))
    }

    @Test
    fun aTappedNameIsReachedTheShortestWayRound() {
        val at = PivotLoop.start(0, 5)
        // The last section, named at the far right, is one back, not four on.
        assertEquals(at - 1, PivotLoop.nearest(at, 4, 5))
        assertEquals(at + 2, PivotLoop.nearest(at, 2, 5))
        assertEquals(at - 2, PivotLoop.nearest(at, 3, 5))
        assertEquals(at, PivotLoop.nearest(at, 0, 5))
        // From the last section, the first is one on.
        val last = PivotLoop.start(4, 5)
        assertEquals(last + 1, PivotLoop.nearest(last, 0, 5))
    }

    @Test
    fun halfwayRoundGoesOn() {
        val at = PivotLoop.start(1, 4)
        assertEquals(at + 2, PivotLoop.nearest(at, 3, 4))
    }

    @Test
    fun oneSectionNeitherLoopsNorMoves() {
        assertEquals(1, PivotLoop.pageCount(1))
        assertEquals(0, PivotLoop.start(0, 1))
        assertEquals(0, PivotLoop.sectionOf(0, 1))
        assertEquals(0, PivotLoop.nearest(0, 0, 1))
        assertEquals(0..0, PivotLoop.stripPages(0, 1))
        assertTrue(PivotLoop.isOffered(0, 1))
        assertEquals(1f, PivotLoop.edge(0f, 1))
    }

    @Test
    fun withTwoSectionsNextAndPreviousAreTheOther() {
        val at = PivotLoop.start(0, 2)
        assertEquals(1, PivotLoop.sectionOf(at + 1, 2))
        assertEquals(1, PivotLoop.sectionOf(at - 1, 2))
        assertEquals(at + 1, PivotLoop.nearest(at, 1, 2))
        assertEquals(at + 2, PivotLoop.nearest(at + 1, 0, 2))
        // Both names are offered; the repeats at either end are not.
        assertTrue(PivotLoop.isOffered(0, 2))
        assertTrue(PivotLoop.isOffered(1, 2))
        assertFalse(PivotLoop.isOffered(2, 2))
        assertFalse(PivotLoop.isOffered(-1, 2))
    }

    @Test
    fun theStripShowsEachOtherSectionOnceToTheRight() {
        // At rest, every name of the lap shows and the next lap's first is out of sight.
        assertEquals(1f, PivotLoop.edge(0f, 4))
        assertEquals(1f, PivotLoop.edge(3f, 4))
        assertEquals(0f, PivotLoop.edge(4f, 4))
        // Halfway through a swipe on, the repeat of the section being left is half in.
        assertEquals(0.5f, PivotLoop.edge(3.5f, 4))
        // The row laid out changes as a swipe passes halfway, from 100 to 101 in view: the name
        // joining at the right end and the one leaving at the left are both fully faded then.
        assertEquals(98..104, PivotLoop.stripPages(100, 4))
        assertEquals(99..105, PivotLoop.stripPages(101, 4))
        assertEquals(0f, PivotLoop.edge(105 - 100.5f, 4))
        assertEquals(0f, PivotLoop.edge(98 - 100.5f, 4))
    }

    @Test
    fun aDragAcrossNamesOfUnequalWidthKeepsUpWithTheFinger() {
        val widths = mapOf(1000 to 200, 1001 to 50)
        val step = { page: Int -> widths[page] ?: 0 }
        // Within one name, a page's width for that name's width.
        assertEquals(100f, PivotLoop.dragPixels(1000.1f, -20f, 1000f, step), 0.5f)
        // Crossing from the 200 wide name into the 50 wide one: 20 pixels finish the first
        // (a tenth of a page), the other 20 are two fifths of the next.
        assertEquals(500f, PivotLoop.dragPixels(1000.9f, -40f, 1000f, step), 0.5f)
        // Back the same way.
        assertEquals(-500f, PivotLoop.dragPixels(1001.4f, 40f, 1000f, step), 0.5f)
        // Past the names laid out, one pixel for one.
        assertEquals(-30f, PivotLoop.dragPixels(999.5f, 30f, 1000f, step), 0.5f)
    }

    @Test
    fun noSectionsOfferNothing() {
        assertEquals(0, PivotLoop.pageCount(0))
        assertFalse(PivotLoop.isOffered(0, 0))
    }

    @Test
    fun aTwistLeftAtAnEndAimsForTheMiddleLap() {
        // Sat on page 0 with one section, then grown to three: the nearest copy of section 2
        // would be page -1, off the row.
        assertEquals(PivotLoop.start(2, 3), PivotLoop.target(0, 2, 3))
        assertEquals(2, PivotLoop.sectionOf(PivotLoop.target(0, 2, 3), 3))
        // Well inside the row, the shortest way round as before.
        val at = PivotLoop.start(0, 5)
        assertEquals(at - 1, PivotLoop.target(at, 4, 5))
    }

    @Test
    fun eachSectionIsHeldByExactlyOnePageWhereverThePagesAre() {
        for (sections in 1..5) {
            val middle = PivotLoop.start(0, sections)
            for (tenth in -25..25) {
                val position = middle + tenth / 10f
                val pages = (middle - 3 * sections)..(middle + 3 * sections)
                val held = pages.filter { PivotLoop.holds(it, position, sections) }.map { PivotLoop.sectionOf(it, sections) }
                if (sections == 1) continue
                assertEquals("$sections sections at $position", (0 until sections).toList(), held.sorted())
            }
        }
        // With two, the copy the pages are moving toward holds the other section.
        assertTrue(PivotLoop.holds(101, 100.1f, 2))
        assertFalse(PivotLoop.holds(99, 100.1f, 2))
        assertTrue(PivotLoop.holds(99, 99.9f, 2))
        // The page in view always holds its section.
        assertTrue(PivotLoop.holds(100, 100f, 3))
    }

    @Test
    fun aSectionIsKeptByItsNameWithRepeatsAndUnnamedOnesApart() {
        val tabs = listOf("all", "new", "all")
        assertEquals(PivotLoop.keepKey(listOf("new", "all"), 1), PivotLoop.keepKey(tabs, 0))
        assertTrue(PivotLoop.keepKey(tabs, 0) != PivotLoop.keepKey(tabs, 2))
        // A section past the names, and one named like a place, never meet.
        assertTrue(PivotLoop.keepKey(listOf("#1"), 0) != PivotLoop.keepKey(emptyList(), 1))
        // A name that looks like a repeat's key still keeps apart from the repeat.
        val tricky = listOf("all", "all", "all\n1", "1:all")
        assertEquals(tricky.size, tricky.indices.map { PivotLoop.keepKey(tricky, it) }.toSet().size)
    }

    @Test
    fun aHeldSectionIsFoundAgainAmongOthersOfItsName() {
        val tabs = listOf("all", "new", "all")
        assertEquals(1, PivotLoop.occurrence(tabs, 2))
        assertEquals(2, PivotLoop.find(tabs, "all", PivotLoop.occurrence(tabs, 2)))
        assertEquals(0, PivotLoop.find(tabs, "all", 0))
        // A section moved along by one added before it is still found by name and repeat.
        assertEquals(3, PivotLoop.find(listOf("top", "all", "new", "all"), "all", 1))
        // One whose repeat has gone is not mistaken for the first of its name.
        assertEquals(null, PivotLoop.find(listOf("all", "new"), "all", 1))
        assertEquals(null, PivotLoop.find(tabs, null, 0))
    }

    @Test
    fun aSectionWithNoNameIsHeldByItsPlaceAlone() {
        val held = HeldSection()
        held.keep(listOf("all", "new"), 0)
        held.keep(listOf("all", "new"), 2)
        assertEquals(null, held.name)
        assertEquals(2, held.section)
        // Saved and brought back, it is still a section held, with no name to be found by.
        val saved = with(HeldSection.Saver) { SaverScope { true }.save(held) }!!
        val back = HeldSection.Saver.restore(saved)!!
        assertTrue(back.ever)
        assertEquals(null, back.name)
        assertEquals(2, back.section)
        // One never held saves nothing.
        assertEquals(null, with(HeldSection.Saver) { SaverScope { true }.save(HeldSection()) })
    }
}
