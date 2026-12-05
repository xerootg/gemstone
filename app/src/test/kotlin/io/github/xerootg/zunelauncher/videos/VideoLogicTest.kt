package io.github.xerootg.zunelauncher.videos

import io.github.xerootg.zunelauncher.media.PlayState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoLogicTest {
    @Test
    fun lengthLine() {
        assertEquals("1:02:45", lengthLine(3_765_000))
        assertEquals("0:42", lengthLine(42_000))
        // A source that does not know the length shows nothing rather than 0:00.
        assertEquals("", lengthLine(0))
    }

    @Test
    fun aSeekHasLandedOnlyOnceThePositionIsNearItsTarget() {
        assertTrue(seekLanded(positionMs = 60_000, targetMs = 60_000))
        // Playing on a little before the next report still counts.
        assertTrue(seekLanded(positionMs = 60_250, targetMs = 60_000))
        // A report from the old place, sent before the seek got there, does not.
        assertFalse(seekLanded(positionMs = 12_000, targetMs = 60_000))
    }

    @Test
    fun controlsHideOnlyWhileAVideoIsHeardAndNothingIsHeld() {
        assertTrue(controlsHideThemselves(PlayState.Playing, held = false))
        // A finger on a button or the line: hiding now would take the control from under it.
        assertFalse(controlsHideThemselves(PlayState.Playing, held = true))
        for (state in listOf(PlayState.Paused, PlayState.Buffering, PlayState.Ended, PlayState.Idle)) {
            assertFalse(controlsHideThemselves(state, held = false))
        }
    }

    @Test
    fun controlsComeBackWhenTheVideoStopsBeingHeard() {
        assertTrue(controlsShowThemselves(PlayState.Paused, departing = false))
        assertTrue(controlsShowThemselves(PlayState.Ended, departing = false))
        // A pause for data is not a stop; the controls may stay out of the way.
        assertFalse(controlsShowThemselves(PlayState.Buffering, departing = false))
        assertFalse(controlsShowThemselves(PlayState.Playing, departing = false))
        assertFalse(controlsShowThemselves(PlayState.Idle, departing = false))
        // Leaving pauses the video; the page turning away should not light up its controls.
        assertFalse(controlsShowThemselves(PlayState.Paused, departing = true))
    }

    @Test
    fun theScreenStaysOnThroughABuffer() {
        assertTrue(keepsScreenOn(PlayState.Playing))
        assertTrue(keepsScreenOn(PlayState.Buffering))
        assertFalse(keepsScreenOn(PlayState.Paused))
        assertFalse(keepsScreenOn(PlayState.Ended))
        assertFalse(keepsScreenOn(PlayState.Idle))
    }

    @Test
    fun videoLinesSayWhereAPartlyWatchedVideoWasLeft() {
        assertEquals("2004 · 1:52:03", videoLine("2004", 6_723_000, 0))
        assertEquals("2004 · 42:10 of 1:52:03", videoLine("2004", 6_723_000, 2_530_000))
        assertEquals("episode 2 · from 10:00", videoLine("episode 2", 0, 600_000))
        assertEquals("", videoLine("", 0, 0))
    }

    @Test
    fun fillingGrowsThePictureByTheRatioOfTheTwoShapes() {
        assertEquals(2.2f / 1.78f, fillScale(2.2f, 1.78f), 0.0001f)
        assertEquals(2.4f / 2.2f, fillScale(2.2f, 2.4f), 0.0001f)
        assertEquals(1f, fillScale(1.78f, 1.78f), 0.0001f)
        assertEquals(1f, fillScale(2f, 0f), 0.0001f)
    }

    @Test
    fun turnedControlsSpreadAcrossAWiderPhone() {
        val plain = turnedControls(0f)
        assertEquals(84f, plain.previousLeft, 0.001f)
        assertEquals(164f, plain.playLeft, 0.001f)
        assertEquals(316f, plain.nextLeft, 0.001f)
        assertEquals(364f, plain.scrubWidth, 0.001f)
        val wide = turnedControls(130f)
        assertEquals(wide.width / 2f, wide.playLeft + 76f, 0.001f)
        assertEquals(58f, wide.width - wide.scrubLeft - wide.scrubWidth, 0.001f)
        assertEquals(wide.width, wide.zoomLeft + 48f + 8f, 0.001f)
    }

    @Test
    fun uprightControlsFitAcross272Units() {
        val upright = uprightControls(100f)
        assertEquals(272f, upright.nextLeft + 60f, 0.001f)
        assertEquals(upright.playLeft + 152f, upright.nextLeft, 0.001f)
        assertEquals(272f, upright.scrubLeft * 2 + upright.scrubWidth, 0.001f)
        assertEquals(580f, upright.height, 0.001f)
        assertTrue(upright.scrubTop + 68f <= upright.height)
    }
}
