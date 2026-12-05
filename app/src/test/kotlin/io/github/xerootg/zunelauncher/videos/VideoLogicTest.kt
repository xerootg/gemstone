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
    fun controlsHideOnlyWhileAVideoIsHeard() {
        assertTrue(controlsHideThemselves(PlayState.Playing, scrubbing = false))
        assertFalse(controlsHideThemselves(PlayState.Playing, scrubbing = true))
        for (state in listOf(PlayState.Paused, PlayState.Buffering, PlayState.Ended, PlayState.Idle)) {
            assertFalse(controlsHideThemselves(state, scrubbing = false))
        }
    }

    @Test
    fun theBigButtonFollowsWhatTheOwnerAskedFor() {
        assertTrue(showsPause(PlayState.Playing))
        assertTrue(showsPause(PlayState.Buffering))
        assertFalse(showsPause(PlayState.Paused))
        assertFalse(showsPause(PlayState.Ended))
        assertFalse(showsPause(PlayState.Idle))
    }

    @Test
    fun controlsComeBackWhenTheVideoStopsBeingHeard() {
        assertTrue(controlsShowThemselves(PlayState.Paused))
        assertTrue(controlsShowThemselves(PlayState.Ended))
        // A pause for data is not a stop; the controls may stay out of the way.
        assertFalse(controlsShowThemselves(PlayState.Buffering))
        assertFalse(controlsShowThemselves(PlayState.Playing))
        assertFalse(controlsShowThemselves(PlayState.Idle))
    }

    @Test
    fun theScreenStaysOnThroughABuffer() {
        assertTrue(keepsScreenOn(PlayState.Playing))
        assertTrue(keepsScreenOn(PlayState.Buffering))
        assertFalse(keepsScreenOn(PlayState.Paused))
        assertFalse(keepsScreenOn(PlayState.Ended))
        assertFalse(keepsScreenOn(PlayState.Idle))
    }
}
