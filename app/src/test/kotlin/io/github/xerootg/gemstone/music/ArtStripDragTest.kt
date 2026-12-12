package io.github.xerootg.gemstone.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtStripDragTest {
    private val fling = 1000f

    @Test
    fun farEnoughSkipsByPlace() {
        assertEquals(1, stripRelease(-0.3f, 0f, fling))
        assertEquals(-1, stripRelease(0.3f, 0f, fling))
        assertEquals(0, stripRelease(0.1f, 200f, fling))
    }

    @Test
    fun aQuickFlickSkipsHoweverShort() {
        // The finger moving left goes on to the next song.
        assertEquals(1, stripRelease(-0.05f, -3000f, fling))
        assertEquals(-1, stripRelease(0.05f, 3000f, fling))
        assertEquals(0, stripRelease(-0.05f, -500f, fling))
    }

    @Test
    fun aFlickBackCallsTheSkipOff() {
        assertEquals(0, stripRelease(-0.4f, 2000f, fling))
        assertEquals(0, stripRelease(0.4f, -2000f, fling))
    }

    @Test
    fun followsTheFingerTowardASong() {
        assertEquals(-0.4f, stripDrag(-0.4f, hasNext = true, hasPrevious = false), 0f)
        assertEquals(0.4f, stripDrag(0.4f, hasNext = false, hasPrevious = true), 0f)
    }

    @Test
    fun givesWayNoFurtherThanASixthWithNothingBeyond() {
        var last = 0f
        for (step in 1..100) {
            val travel = step / 100f
            val shown = stripDrag(travel, hasNext = true, hasPrevious = false)
            assertTrue(shown > last)
            assertTrue(shown < StripGive)
            assertTrue("never more than the finger", shown < travel)
            last = shown
        }
        assertEquals(-stripDrag(0.5f, hasNext = false, hasPrevious = false), stripDrag(-0.5f, hasNext = false, hasPrevious = false), 0f)
        // A drag caught on its way back picks up where it shows.
        val shown = stripDrag(0.6f, hasNext = false, hasPrevious = false)
        assertEquals(0.6f, stripTravel(shown, hasNext = false, hasPrevious = false), 0.001f)
    }

    @Test
    fun aCoverCaughtFurtherOutThanItGivesMovesOneForOne() {
        // Within the give, a caught cover is picked up where it shows.
        val near = StripGive / 2f
        assertTrue(!caughtBeyondGive(near))
        assertEquals(near, stripDrag(stripTravel(near, hasNext = false, hasPrevious = false), hasNext = false, hasPrevious = false), 0.001f)
        // A song still arriving can stand further out than giving way reaches: that drag is one for one.
        assertTrue(caughtBeyondGive(0.6f))
        assertTrue(caughtBeyondGive(-0.6f))
        val travel = stripTravel(0.6f, hasNext = true, hasPrevious = true)
        assertEquals(0.6f, stripDrag(travel, hasNext = true, hasPrevious = true), 0f)
        assertEquals(0.59f, stripDrag(travel - 0.01f, hasNext = true, hasPrevious = true), 0.0001f)
    }
}
