package io.github.xerootg.zunelauncher.scrobbling

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenTallyTest {
    private val tally = ListenTally()
    private var now = 0L
    private val wallStart = 1_700_000_000_000L

    // Looks at the player once a second for [seconds], as the service does while it plays.
    private fun run(play: Long, seconds: Int, playing: Boolean = true, paused: Boolean = false, durationMs: Long = 200_000): List<Tallied> {
        val found = ArrayList<Tallied>()
        repeat(seconds) {
            found += tally.observe(play, playing, paused, durationMs, now, wallStart + now)
            now += 1000
        }
        found += tally.observe(play, playing, paused, durationMs, now, wallStart + now)
        return found
    }

    private fun List<Tallied>.heard() = filterIsInstance<Tallied.Heard>()

    @Test
    fun halfTheLengthOrFourMinutesWhicheverIsLess() {
        assertEquals(100_000L, ListenTally.neededMs(200_000))
        assertEquals(240_000L, ListenTally.neededMs(600_000))
        assertEquals(15_000L, ListenTally.neededMs(30_000))
        assertNull(ListenTally.neededMs(29_999))
        // Nobody knows the length: four minutes.
        assertEquals(240_000L, ListenTally.neededMs(0))
    }

    @Test
    fun countsOnceHalfIsHeardAndOnlyOnce() {
        assertTrue(run(1, 99).heard().isEmpty())
        val found = run(1, 1)
        assertEquals(listOf(Tallied.Heard(wallStart)), found.heard())
        assertTrue(run(1, 200).heard().isEmpty())
    }

    @Test
    fun longSongsCountAfterFourMinutes() {
        assertTrue(run(1, 239, durationMs = 3_600_000).heard().isEmpty())
        assertEquals(1, run(1, 1, durationMs = 3_600_000).heard().size)
    }

    @Test
    fun pausesAndStallsAddNoTime() {
        run(1, 60)
        // Paused by the owner for ten minutes, then loading for a minute: neither counts.
        assertTrue(run(1, 600, playing = false, paused = true).heard().isEmpty())
        assertTrue(run(1, 60, playing = false, paused = false).heard().isEmpty())
        assertTrue(run(1, 39).heard().isEmpty())
        assertEquals(1, run(1, 1).heard().size)
    }

    @Test
    fun seekingForwardSkipsNoListeningTime() {
        // A seek moves the position, which the tally never reads: thirty seconds heard then a
        // seek to near the end is still thirty seconds.
        run(1, 30)
        val found = tally.observe(1, true, false, 200_000, now, wallStart + now)
        assertTrue(found.heard().isEmpty())
    }

    @Test
    fun shortSongsNeverCount() {
        assertTrue(run(1, 600, durationMs = 25_000).heard().isEmpty())
    }

    @Test
    fun aRepeatIsANewPlay() {
        assertEquals(1, run(1, 100).heard().size)
        val again = run(2, 100)
        assertEquals(1, again.heard().size)
        assertTrue(again.first() is Tallied.PlayingNow)
        // Each play is stamped with when it began.
        assertEquals(wallStart + 100_000, again.heard().single().startedAtMs)
    }

    @Test
    fun playingNowOnStartAndOnResumeAfterAPauseButNotAfterAStall() {
        assertEquals(listOf(Tallied.PlayingNow), run(1, 5))
        assertTrue(run(1, 5, playing = false, paused = false).isEmpty())
        assertTrue(run(1, 5).isEmpty())
        run(1, 5, playing = false, paused = true)
        assertEquals(listOf(Tallied.PlayingNow), run(1, 5))
    }

    @Test
    fun nothingToReportResetsTheCount() {
        run(1, 90)
        tally.observe(null, true, false, 200_000, now, wallStart + now)
        // Back on the same play: it starts again from nothing.
        assertTrue(run(1, 90).heard().isEmpty())
    }
}
