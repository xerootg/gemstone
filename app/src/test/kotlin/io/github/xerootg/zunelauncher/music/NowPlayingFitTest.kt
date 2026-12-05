package io.github.xerootg.zunelauncher.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingFitTest {
    @Test
    fun noSpareHeightChangesNothing() {
        assertEquals(SpareShare(0f, 0f), shareSpareHeight(0f))
    }

    @Test
    fun aShortScreenIsNotSqueezedFurther() {
        // A canvas that had to shrink to fit has no spare height; a negative one must not pull parts up.
        assertEquals(SpareShare(0f, 0f), shareSpareHeight(-30f))
    }

    @Test
    fun twoFifthsGoAboveAndTheRestBelow() {
        val share = shareSpareHeight(125f)
        assertEquals(50f, share.top, 0.001f)
        assertEquals(75f, share.bottom, 0.001f)
    }

    @Test
    fun theWholeSpareHeightIsUsed() {
        for (spare in listOf(1f, 7.5f, 123f, 611f - 488f, 900f)) {
            val share = shareSpareHeight(spare)
            assertEquals(spare, share.top + share.bottom, 0.001f)
            assertTrue("less goes above than below", share.top < share.bottom)
        }
    }

    @Test
    fun theTransportHidesItselfOnlyWhenOpenAndUntouched() {
        assertTrue(transportHidesItself(open = true, held = false))
        assertFalse(transportHidesItself(open = true, held = true))
        assertFalse(transportHidesItself(open = false, held = false))
        assertFalse(transportHidesItself(open = false, held = true))
    }

    @Test
    fun theTransportWaitsAFewSeconds() {
        assertTrue(TransportHideMs in 2_000L..6_000L)
    }
}
