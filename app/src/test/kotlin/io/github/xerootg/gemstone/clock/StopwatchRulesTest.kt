package io.github.xerootg.gemstone.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How the stopwatch reads, and its laps. */
class StopwatchRulesTest {
    private fun now(up: Long, at: Long = 1_000_000L + up, boot: Int = 7) = Now(up, at, boot)

    @Test
    fun aStopwatchThatNeverRanReadsNothing() {
        assertEquals(0L, StopwatchRules.reading(Stopwatch(), now(50L)))
        assertFalse(Stopwatch().running)
    }

    @Test
    fun whileItRunsItReadsTheTimeSinceItBegan() {
        val started = StopwatchRules.start(Stopwatch(), now(1_000L))
        assertTrue(started.running)
        assertEquals(0L, StopwatchRules.reading(started, now(1_000L)))
        assertEquals(12_345L, StopwatchRules.reading(started, now(13_345L)))
    }

    @Test
    fun itMeasuresByUptimeSoAClockChangedUnderItMovesNothing() {
        val started = StopwatchRules.start(Stopwatch(), now(1_000L))
        // The phone's clock is put forward an hour under it: the reading is the same.
        assertEquals(5_000L, StopwatchRules.reading(started, Now(up = 6_000L, at = 1_000_000L + 6_000L + 3_600_000L, boot = 7)))
    }

    @Test
    fun aClockChangedBackwardsUnderItMovesNothingEither() {
        val started = StopwatchRules.start(Stopwatch(), now(1_000L))
        assertEquals(5_000L, StopwatchRules.reading(started, Now(up = 6_000L, at = 1_000_000L - 3_600_000L, boot = 7)))
    }

    @Test
    fun afterThePhoneStartedAgainTheClockMeasuresTheRun() {
        val started = StopwatchRules.start(Stopwatch(), now(1_000L, at = 1_001_000L))
        // Uptime began again at zero with the new start-up.
        assertEquals(3_600_000L, StopwatchRules.reading(started, Now(up = 500L, at = 1_001_000L + 3_600_000L, boot = 8)))
        // A start-up that does not say which it is is known by uptime starting over.
        assertEquals(3_600_000L, StopwatchRules.reading(started, Now(up = 500L, at = 1_001_000L + 3_600_000L, boot = 7)))
    }

    @Test
    fun stoppingKeepsTheReadingAndStartingGoesOnFromIt() {
        val started = StopwatchRules.start(Stopwatch(), now(1_000L))
        val stopped = StopwatchRules.stop(started, now(4_000L))
        assertFalse(stopped.running)
        assertEquals(3_000L, StopwatchRules.reading(stopped, now(90_000L)))
        // Stopping what is stopped changes nothing.
        assertEquals(stopped, StopwatchRules.stop(stopped, now(9_000L)))
        val again = StopwatchRules.start(stopped, now(10_000L))
        assertEquals(3_000L, StopwatchRules.reading(again, now(10_000L)))
        assertEquals(8_000L, StopwatchRules.reading(again, now(15_000L)))
        // Starting what runs lets it run on.
        assertEquals(again, StopwatchRules.start(again, now(20_000L)))
    }

    @Test
    fun lapsAreTakenWhileItRunsAndReadLatestFirst() {
        var watch = StopwatchRules.start(Stopwatch(), now(1_000L))
        // A lap taken before any time has passed is still a lap.
        watch = StopwatchRules.lap(watch, now(1_000L))
        watch = StopwatchRules.lap(watch, now(6_000L))
        watch = StopwatchRules.lap(watch, now(13_000L))
        assertEquals(listOf(0L, 5_000L, 12_000L), watch.laps)
        val laps = StopwatchRules.laps(watch)
        assertEquals(listOf(3, 2, 1), laps.map { it.number })
        assertEquals(listOf(7_000L, 5_000L, 0L), laps.map { it.timeMs })
        assertEquals(listOf(12_000L, 5_000L, 0L), laps.map { it.atMs })
    }

    @Test
    fun stoppedThereIsNoLapToTakeAndAResetClearsEverything() {
        val stopped = StopwatchRules.stop(StopwatchRules.start(Stopwatch(), now(0L)), now(3_000L))
        assertEquals(stopped, StopwatchRules.lap(stopped, now(4_000L)))
        assertEquals(Stopwatch(), StopwatchRules.reset())
    }

    @Test
    fun aStopwatchFromAnotherShapeIsReadWithNothingBelowZero() {
        val saved = Stopwatch(beforeMs = -5L, startedUp = 10L, startedAt = 10L, boot = 1, laps = listOf(-1L, 4L)).let(StopwatchRules::tidy)
        assertEquals(Stopwatch(beforeMs = 0L, startedUp = 10L, startedAt = 10L, boot = 1, laps = listOf(0L, 4L)), saved)
    }
}
