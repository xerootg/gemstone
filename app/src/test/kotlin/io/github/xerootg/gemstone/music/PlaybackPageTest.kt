package io.github.xerootg.gemstone.music

import io.github.xerootg.gemstone.media.SleepState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackPageTest {
    @Test
    fun theCornerBadgeShowsMinutesLeftRoundedUp() {
        assertNull(sleepBadge(SleepState.Off, null))
        assertEquals("end", sleepBadge(SleepState.AtEnd, null))
        val counting = SleepState.Counting(30, 30 * 60_000L, since = null)
        assertEquals("30", sleepBadge(counting, 30 * 60_000L))
        assertEquals("23", sleepBadge(counting, 22 * 60_000L + 1L))
        assertEquals("1", sleepBadge(counting, 5_000L))
        // With no reading from the clock, what was left when it last stopped counting.
        assertEquals("30", sleepBadge(counting, null))
    }

    @Test
    fun aScreenReaderHearsTheTimerInWords() {
        assertEquals("sleep timer off", sleepStateWords(SleepState.Off, null))
        assertEquals("sleep timer, 23 minutes left", sleepStateWords(SleepState.Counting(30, 0L, null), 23 * 60_000L))
    }
}
