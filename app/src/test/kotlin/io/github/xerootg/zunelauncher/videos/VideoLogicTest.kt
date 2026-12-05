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
}
