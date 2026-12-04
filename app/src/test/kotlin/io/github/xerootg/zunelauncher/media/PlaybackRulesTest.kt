package io.github.xerootg.zunelauncher.media

import androidx.media3.common.C
import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRulesTest {
    @Test
    fun playState() {
        assertEquals(PlayState.Playing, PlaybackRules.playState(Player.STATE_READY, true, true))
        // Ready and wanting to play but held back, as when another app has audio focus.
        assertEquals(PlayState.Paused, PlaybackRules.playState(Player.STATE_READY, true, false))
        assertEquals(PlayState.Paused, PlaybackRules.playState(Player.STATE_READY, false, false))
        assertEquals(PlayState.Buffering, PlaybackRules.playState(Player.STATE_BUFFERING, true, false))
        assertEquals(PlayState.Paused, PlaybackRules.playState(Player.STATE_BUFFERING, false, false))
        assertEquals(PlayState.Idle, PlaybackRules.playState(Player.STATE_IDLE, true, false))
        assertEquals(PlayState.Ended, PlaybackRules.playState(Player.STATE_ENDED, true, false))
    }

    @Test
    fun playPauseFollowsIntentNotSound() {
        fun action(state: Int, playWhenReady: Boolean, items: Int = 3) = PlaybackRules.playPauseAction(state, playWhenReady, items)
        assertEquals(PlayPauseAction.Pause, action(Player.STATE_READY, true))
        // Buffering, or held back by audio focus: nothing is heard yet, but the press must pause.
        assertEquals(PlayPauseAction.Pause, action(Player.STATE_BUFFERING, true))
        assertEquals(PlayPauseAction.Play, action(Player.STATE_BUFFERING, false))
        assertEquals(PlayPauseAction.Play, action(Player.STATE_READY, false))
        // Ended or never prepared: play starts things again even though play was last asked for.
        assertEquals(PlayPauseAction.Play, action(Player.STATE_ENDED, true))
        assertEquals(PlayPauseAction.Play, action(Player.STATE_IDLE, true))
        assertEquals(PlayPauseAction.Nothing, action(Player.STATE_READY, true, items = 0))
        assertEquals(PlayPauseAction.Nothing, action(Player.STATE_IDLE, false, items = 0))
    }

    @Test
    fun ongoingOnlyWhileMoreIsMeantToBeHeard() {
        assertTrue(PlaybackRules.isOngoing(Player.STATE_READY, true, 3))
        assertTrue(PlaybackRules.isOngoing(Player.STATE_BUFFERING, true, 3))
        assertFalse(PlaybackRules.isOngoing(Player.STATE_READY, false, 3))
        // Played to the end of the queue: play is still asked for, but nothing more will come.
        assertFalse(PlaybackRules.isOngoing(Player.STATE_ENDED, true, 3))
        assertFalse(PlaybackRules.isOngoing(Player.STATE_IDLE, true, 3))
        assertFalse(PlaybackRules.isOngoing(Player.STATE_READY, true, 0))
    }

    @Test
    fun repeatModeRoundTrips() {
        for (mode in RepeatMode.entries) {
            assertEquals(mode, PlaybackRules.repeatMode(PlaybackRules.playerRepeatMode(mode)))
        }
    }

    @Test
    fun playNextGoesRightAfterTheCurrentItem() {
        assertEquals(0, PlaybackRules.playNextIndex(queueSize = 0, currentIndex = 0))
        assertEquals(0, PlaybackRules.playNextIndex(queueSize = 0, currentIndex = -1))
        assertEquals(3, PlaybackRules.playNextIndex(queueSize = 5, currentIndex = 2))
        assertEquals(5, PlaybackRules.playNextIndex(queueSize = 5, currentIndex = 4))
    }

    @Test
    fun unknownTimesBecomeZero() {
        assertEquals(0, PlaybackRules.knownTime(C.TIME_UNSET))
        assertEquals(0, PlaybackRules.knownTime(-5))
        assertEquals(1500, PlaybackRules.knownTime(1500))
    }

    @Test
    fun validIndex() {
        assertTrue(PlaybackRules.validIndex(0, 1))
        assertFalse(PlaybackRules.validIndex(1, 1))
        assertFalse(PlaybackRules.validIndex(-1, 3))
    }
}
