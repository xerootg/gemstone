package io.github.xerootg.zunelauncher.home

import io.github.xerootg.zunelauncher.media.PlayState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeMusicTest {
    @Test
    fun noMusicIsClaimedOnlyWhenMusicCouldBeRead() {
        assertEquals(MusicReach.None, musicReach(any = false, readable = true))
        assertEquals(MusicReach.NoAccess, musicReach(any = false, readable = false))
        assertEquals(MusicReach.NoAccess, musicReach(any = null, readable = false))
    }

    @Test
    fun foundMusicWinsWhateverTheAccess() {
        assertEquals(MusicReach.Some, musicReach(any = true, readable = false))
        assertEquals(MusicReach.Some, musicReach(any = true, readable = null))
    }

    @Test
    fun nothingIsSaidBeforeTheSourcesAnswer() {
        assertEquals(MusicReach.Unknown, musicReach(any = null, readable = null))
        assertEquals(MusicReach.Unknown, musicReach(any = null, readable = true))
        assertEquals(MusicReach.Unknown, musicReach(any = false, readable = null))
        assertEquals(null, MusicReach.Unknown.line)
    }

    @Test
    fun theStripButtonSaysWhatATapDoes() {
        assertEquals(StripState(true, "pause"), stripState(audio = true, PlayState.Playing, MusicReach.Some))
        assertEquals(StripState(true, "pause"), stripState(audio = true, PlayState.Buffering, MusicReach.Some))
        assertEquals(StripState(true, "play"), stripState(audio = true, PlayState.Paused, MusicReach.None))
        assertEquals(StripState(true, "shuffle all music"), stripState(audio = false, PlayState.Idle, MusicReach.Some))
        assertEquals("allow music access", stripState(audio = false, PlayState.Idle, MusicReach.NoAccess).description)
    }

    @Test
    fun theStripButtonGreysOnlyWhenThereIsSurelyNoMusic() {
        assertFalse(stripState(audio = false, PlayState.Idle, MusicReach.None).enabled)
        assertTrue(stripState(audio = false, PlayState.Idle, MusicReach.Unknown).enabled)
        assertTrue(stripState(audio = false, PlayState.Idle, MusicReach.NoAccess).enabled)
    }
}
