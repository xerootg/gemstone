package io.github.xerootg.zunelauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RingTest {
    @Test
    fun aRingIsSolidAcrossItsThicknessAndSoftAtBothEdges() {
        val ring = RingStops(radius = 25f, half = 1.2f, feather = 1f)
        assertEquals(27.2f, ring.outer, 1e-4f)
        assertEquals(22.8f / 27.2f, ring.inner, 1e-4f)
        assertEquals(23.8f / 27.2f, ring.solidFrom, 1e-4f)
        assertEquals(26.2f / 27.2f, ring.solidTo, 1e-4f)
        assertTrue(ring.inner < ring.solidFrom && ring.solidFrom < ring.solidTo && ring.solidTo < 1f)
    }

    @Test
    fun aRingTooSmallForItsSoftEdgeStartsAtTheCentre() {
        val ring = RingStops(radius = 1f, half = 1f, feather = 1f)
        assertEquals(0f, ring.inner, 0f)
        assertEquals(0f, ring.solidFrom, 0f)
    }

    @Test
    fun everyHaloIsClearInTheMiddleAndGoneAtItsEdge() {
        for (look in RingLook.entries) {
            val stops = look.halo
            assertEquals(0f, stops.first().second, 0f)
            assertEquals(0f, stops.last().second, 0f)
            assertTrue(stops.zipWithNext().all { (a, b) -> a.first < b.first })
            assertTrue(stops.all { it.first in 0f..1f && it.second in 0f..1f })
        }
    }

    @Test
    fun everyHaloIsBrightestOutsideItsButtonsRing() {
        // The transport's play button is left out: its halo is barely wider than its ring, so
        // the shared stops put the brightest part just inside it.
        val specs = with(RoundSpec) {
            listOf(Toolbar, Row, Corner, Strip, Back, Control, NowPlayingSkip, NowPlayingPlay, VideoPlay, VideoBack, Wide, Expand)
        }
        for (spec in specs) {
            // The ring's middle as a share of the halo's radius, which is where the stops are measured.
            val ringShare = spec.ring * spec.look.ringAt / spec.halo
            val peak = spec.look.halo.maxBy { it.second }.first
            assertTrue("peak $peak inside ring $ringShare", peak > ringShare)
        }
    }
}
