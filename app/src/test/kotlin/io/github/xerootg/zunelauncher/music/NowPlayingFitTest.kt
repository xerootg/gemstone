package io.github.xerootg.zunelauncher.music

import io.github.xerootg.zunelauncher.ui.RoundSpec
import io.github.xerootg.zunelauncher.ui.TypeRule
import io.github.xerootg.zunelauncher.ui.ZuneType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test
    fun onTouchKeepsTheLayoutAsItWas() {
        assertEquals(488f, nowPlayingHeight(transportShown = false), 0.001f)
        for (spare in listOf(0f, 125f, 300f)) {
            val share = shareSpareHeight(spare)
            val places = nowPlayingPlaces(spare, transportShown = false)
            assertNull(places.transportTop)
            assertEquals(share.top, places.blockShift, 0.001f)
            assertEquals(424f + share.top + share.bottom, places.controlsTop, 0.001f)
        }
    }

    @Test
    fun theRowMakesTheCanvasTallerInsteadOfOverlapping() {
        // With no spare height the canvas is shrunk to fit, so every part keeps its own room.
        assertEquals(488f + TransportRowHeight, nowPlayingHeight(transportShown = true), 0.001f)
        val places = nowPlayingPlaces(0f, transportShown = true)
        assertEquals(0f, places.blockShift, 0.001f)
        assertEquals(424f, places.transportTop!!, 0.001f)
        assertEquals(424f + TransportRowHeight, places.controlsTop, 0.001f)
        assertEquals(nowPlayingHeight(transportShown = true), places.controlsTop + RoundSpec.Control.cellHeight, 0.001f)
    }

    @Test
    fun theRowStaysOnTopOfShuffleAndRepeatAtTheFoot() {
        for (spare in listOf(1f, 80f, 250f)) {
            val share = shareSpareHeight(spare)
            val places = nowPlayingPlaces(spare, transportShown = true)
            assertEquals(share.top, places.blockShift, 0.001f)
            assertEquals(places.controlsTop - TransportRowHeight, places.transportTop!!, 0.001f)
            // The controls end at the foot of the taller canvas plus all the spare height.
            assertEquals(nowPlayingHeight(transportShown = true) + spare, places.controlsTop + RoundSpec.Control.cellHeight, 0.001f)
        }
    }

    @Test
    fun theRowStandsOnTheControlsColumns() {
        // Previous, play and next side by side from the row's left edge, middle by middle.
        val skip = RoundSpec.NowPlayingSkip.cellWidth
        val play = RoundSpec.NowPlayingPlay.cellWidth
        val middles = listOf(TransportRowLeft + skip / 2, TransportRowLeft + skip + play / 2, TransportRowLeft + skip + play + skip / 2)
        middles.zip(ControlColumns).forEach { (row, column) -> assertEquals(column, row, 0.001f) }
        assertTrue(RoundSpec.NowPlayingPlay.cellHeight <= TransportRowHeight)
        assertTrue(RoundSpec.NowPlayingSkip.cellHeight <= TransportRowHeight)
        assertTrue("play is the largest", RoundSpec.NowPlayingPlay.ring > RoundSpec.NowPlayingSkip.ring)
    }

    @Test
    fun previousLeadsNowhereOnlyAtTheVeryStartOfTheFirstSong() {
        assertFalse(skipsAvailable(hasPrevious = false, positionMs = 0, upNextCount = 2).previous)
        assertTrue(skipsAvailable(hasPrevious = false, positionMs = 1_500, upNextCount = 2).previous)
        assertTrue(skipsAvailable(hasPrevious = true, positionMs = 0, upNextCount = 2).previous)
    }

    @Test
    fun nextLeadsSomewhereWhileASongIsUpNext() {
        assertTrue(skipsAvailable(hasPrevious = true, positionMs = 0, upNextCount = 1).next)
        assertFalse(skipsAvailable(hasPrevious = true, positionMs = 0, upNextCount = 0).next)
    }

    @Test
    fun theAlbumLineKeepsItsPlaceAndTheArtistStandsAboveIt() {
        val one = topLines(1)
        val two = topLines(2)
        assertEquals(one.albumBaseline, two.albumBaseline, 0.001f)
        assertEquals(one.artistBaselines.last(), two.artistBaselines.last(), 0.001f)
        assertEquals(ArtistLinePitch, two.artistBaselines[1] - two.artistBaselines[0], 0.001f)
    }

    @Test
    fun theAlbumLineSitsClearOfTheCover() {
        // The cover starts 72 units below the block's top; the album line's descenders, about a
        // fifth of its 26.7-unit size below the baseline, end well before it.
        val descent = 0.21f * TypeRule.emUnits(ZuneType.Big.fontSize.value)
        assertTrue(72f - (topLines(1).albumBaseline + descent) >= 4f)
    }

    @Test
    fun aTwoLineArtistStaysBelowTheBackButton() {
        // The back button's ring ends about 58 units down the canvas, 30 above the block's top.
        val capTop = topLines(2).artistBaselines.first() - 0.7f * TypeRule.emUnits(ZuneType.BigHeavy.fontSize.value)
        assertTrue(88f + capTop > 58f + 20f)
    }

    @Test
    fun theControlsStandOnThreeEvenColumns() {
        assertEquals(ControlColumns[1] - ControlColumns[0], ControlColumns[2] - ControlColumns[1], 0.001f)
        assertEquals(136f, ControlColumns[1], 0.001f)
    }
}
