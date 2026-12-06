package io.github.xerootg.zunelauncher.home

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
        assertEquals(StripState(true, "pause", pauses = true), stripState(audio = true, ongoing = true, MusicReach.Some))
        assertEquals(StripState(true, "play"), stripState(audio = true, ongoing = false, MusicReach.None))
        assertEquals(StripState(true, "shuffle all music"), stripState(audio = false, ongoing = false, MusicReach.Some))
        assertEquals("allow music access", stripState(audio = false, ongoing = false, MusicReach.NoAccess).description)
    }

    @Test
    fun theStripButtonGreysOnlyWhenThereIsSurelyNoMusic() {
        assertFalse(stripState(audio = false, ongoing = false, MusicReach.None).enabled)
        assertTrue(stripState(audio = false, ongoing = false, MusicReach.Unknown).enabled)
        assertTrue(stripState(audio = false, ongoing = false, MusicReach.NoAccess).enabled)
    }

    @Test
    fun aSourceInTroubleIsNamedBeforeAccessWhenNothingCanBeRead() {
        assertEquals(MusicReach.Unreachable, musicReach(any = false, readable = false, troubled = true))
        assertEquals(MusicReach.Unreachable, musicReach(any = null, readable = false, troubled = true))
        // Music found, or another source readable, says more than the trouble.
        assertEquals(MusicReach.Some, musicReach(any = true, readable = false, troubled = true))
        assertEquals(MusicReach.None, musicReach(any = false, readable = true, troubled = true))
        assertTrue(stripState(audio = false, ongoing = false, MusicReach.Unreachable).enabled)
    }
}
