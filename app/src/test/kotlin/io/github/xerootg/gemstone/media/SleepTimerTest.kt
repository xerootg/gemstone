package io.github.xerootg.gemstone.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SleepTimerTest {
    private var now = 1_000_000L
    private val timer = SleepTimer { now }

    @Test
    fun minutesCountOnlyWhilePlaying() {
        timer.set(SleepChoice.Minutes(15), playing = true)
        now += 5 * 60_000L
        assertEquals(10 * 60_000L, timer.leftMs())
        timer.playing(false)
        now += 60 * 60_000L
        assertEquals("a pause spends nothing", 10 * 60_000L, timer.leftMs())
        timer.playing(true)
        now += 60_000L
        assertEquals(9 * 60_000L, timer.leftMs())
    }

    @Test
    fun setWhilePausedWaitsForPlay() {
        timer.set(SleepChoice.Minutes(30), playing = false)
        now += 10 * 60_000L
        assertEquals(30 * 60_000L, timer.leftMs())
    }

    @Test
    fun repeatedPlayingReportsDoNotRestartTheCount() {
        timer.set(SleepChoice.Minutes(15), playing = true)
        now += 60_000L
        timer.playing(true)
        now += 60_000L
        assertEquals(13 * 60_000L, timer.leftMs())
    }

    @Test
    fun neverBelowNothing() {
        timer.set(SleepChoice.Minutes(15), playing = true)
        now += 20 * 60_000L
        assertEquals(0L, timer.leftMs())
    }

    @Test
    fun endOfItemAndOffHaveNoMinutes() {
        timer.set(SleepChoice.EndOfItem, playing = true)
        assertEquals(SleepState.AtEnd, timer.state.value)
        assertNull(timer.leftMs())
        timer.cancel()
        assertEquals(SleepState.Off, timer.state.value)
        assertNull(timer.leftMs())
    }

    @Test
    fun ranTurnsItOff() {
        timer.set(SleepChoice.Minutes(15), playing = true)
        timer.ran()
        assertEquals(SleepState.Off, timer.state.value)
        timer.playing(true)
        assertEquals("playing on after it ran starts nothing", SleepState.Off, timer.state.value)
    }

    @Test
    fun fadesOverTheLastHalfMinute() {
        assertEquals(1f, sleepVolume(10 * 60_000L), 0f)
        assertEquals(1f, sleepVolume(SleepFadeMs), 0f)
        assertEquals(0.5f, sleepVolume(SleepFadeMs / 2), 0.001f)
        assertEquals(0f, sleepVolume(0L), 0f)
        assertEquals(0f, sleepVolume(-5L), 0f)
    }

    @Test
    fun leftInWords() {
        assertEquals("less than a minute", sleepLeftWords(59_000L))
        assertEquals("1 minute", sleepLeftWords(60_000L))
        assertEquals("2 minutes", sleepLeftWords(61_000L))
        assertEquals("23 minutes", sleepLeftWords(23 * 60_000L))
        assertEquals("1 hour", sleepMinutesWords(60))
        assertEquals("1 hour 30 minutes", sleepMinutesWords(90))
        assertEquals("2 hours 1 minute", sleepMinutesWords(121))
    }
}
