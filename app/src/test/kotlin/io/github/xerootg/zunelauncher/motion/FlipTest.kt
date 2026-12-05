package io.github.xerootg.zunelauncher.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipTest {
    private fun at(frame: Int) = frame.toFloat() / PageFlip.Frames

    @Test
    fun theLeavingPageTurnsEdgeOnInTwentyFramesThenGoes() {
        assertEquals(Turn(0f, 1f), PageFlip.leaving(0f))
        assertEquals(44.5f, PageFlip.leaving(at(10)).degrees, 0.01f)
        assertEquals(1f, PageFlip.leaving(at(19)).alpha, 0f)
        assertEquals(0f, PageFlip.leaving(at(20)).alpha, 0f)
        assertEquals(0f, PageFlip.leaving(1f).alpha, 0f)
    }

    @Test
    fun theArrivingPageWaitsThenTurnsFlatAndBrightens() {
        assertEquals(0f, PageFlip.arriving(at(15)).alpha, 0f)
        // Just after the wait it shows, nearly edge-on and faint.
        val first = PageFlip.arriving(15.2f / PageFlip.Frames)
        assertTrue(first.degrees < -85f)
        assertEquals(0.4f, first.alpha, 0.02f)
        // A firm settle: most of the turn is done well before the end.
        assertTrue(PageFlip.arriving(at(30)).degrees > -10f)
        assertEquals(Turn(0f, 1f), PageFlip.arriving(1f))
    }

    @Test
    fun bothPagesTurnTheSameWay() {
        // The leaving page turns toward positive angles and the arriving one comes from the
        // negative side of edge-on, so the rotation carries on in one direction.
        assertTrue(PageFlip.leaving(at(10)).degrees > 0f)
        assertTrue(PageFlip.arriving(at(30)).degrees < 0f)
    }
}
