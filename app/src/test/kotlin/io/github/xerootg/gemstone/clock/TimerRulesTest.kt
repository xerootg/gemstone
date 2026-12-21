package io.github.xerootg.gemstone.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** How the timer stands and moves on. */
class TimerRulesTest {
    private fun timer(lengthMs: Long = 5 * 60_000L) = Timer(lengthMs, name = "tea")

    @Test
    fun aTimerWithNeitherAnEndNorARestIsIdle() {
        assertEquals(TimerState.Idle, TimerRules.state(timer(), now = 0L))
        assertEquals(TimerState.Running, TimerRules.state(timer().copy(endsAt = 10L), now = 0L))
        // One whose end has passed waits for Android to say so, and still counts as running.
        assertEquals(TimerState.Running, TimerRules.state(timer().copy(endsAt = 10L), now = 20L))
        assertEquals(TimerState.Held, TimerRules.state(timer().copy(leftMs = 10L), now = 20L))
    }

    @Test
    fun whatIsLeftIsNeverLessThanNothing() {
        assertEquals(5 * 60_000L, TimerRules.left(timer(), now = 0L))
        assertEquals(4 * 60_000L, TimerRules.left(timer().copy(endsAt = 5 * 60_000L), now = 60_000L))
        assertEquals(0L, TimerRules.left(timer().copy(endsAt = 5 * 60_000L), now = 6 * 60_000L))
        assertEquals(30_000L, TimerRules.left(timer().copy(leftMs = 30_000L), now = 99L))
    }

    @Test
    fun itRunsItsWholeLengthAndThenTheRestItWasHeldWith() {
        val started = TimerRules.start(timer(), now = 1_000L)
        assertEquals(timer().copy(endsAt = 301_000L), started)
        val held = TimerRules.hold(started, now = 61_000L)
        assertEquals(timer().copy(leftMs = 240_000L), held)
        assertEquals(timer().copy(endsAt = 361_000L), TimerRules.start(held, now = 121_000L))
        // Held when its end has come, there is nothing left to run.
        assertEquals(timer().copy(leftMs = 0L), TimerRules.hold(started, now = 400_000L))
    }

    @Test
    fun holdingWhatIsHeldChangesNothingAndCancellingKeepsTheLength() {
        val held = timer().copy(leftMs = 240_000L)
        assertEquals(held, TimerRules.hold(held, now = 0L))
        assertEquals(timer(), TimerRules.cancel(held))
        assertEquals(timer(), TimerRules.cancel(timer().copy(endsAt = 10L)))
    }

    @Test
    fun aLengthStaysBetweenASecondAndADay() {
        assertEquals(Timer(TimerRules.LEAST_MS), TimerRules.ofLength(500L))
        assertEquals(Timer(TimerRules.MOST_MS), TimerRules.ofLength(TimerRules.MOST_MS * 2))
        assertEquals(Timer(90_000L, "tea"), TimerRules.ofLength(90_000L, "tea"))
        assertEquals(Timer(TimerRules.FIRST_MS), Timer(TimerRules.FIRST_MS).let(TimerRules::tidy))
    }

    @Test
    fun aTypedLengthIsAnHourAndAMinuteUpToADay() {
        assertEquals(5_400_000L, TimerRules.typed("1", "30"))
        assertEquals(TimerRules.MOST_MS, TimerRules.typed("24", "00"))
        assertEquals(60_000L, TimerRules.typed(" 0 ", "01"))
        assertNull(TimerRules.typed("24", "1"))
        assertNull(TimerRules.typed("0", "0"))
        assertNull(TimerRules.typed("2", "60"))
        assertNull(TimerRules.typed("two", "5"))
        assertNull(TimerRules.typed("", "5"))
    }

    @Test
    fun aLengthSplitsBackIntoItsHoursAndMinutes() {
        assertEquals(24 to 0, TimerRules.split(TimerRules.MOST_MS))
        assertEquals(1 to 30, TimerRules.split(5_400_000L))
        assertEquals(0 to 5, TimerRules.split(TimerRules.FIRST_MS))
    }

    @Test
    fun aTimerFromAnotherShapeIsReadAsOneThisVersionKeeps() {
        val saved = Timer(500L, endsAt = 10L, leftMs = 10L).let(TimerRules::tidy)
        assertEquals(Timer(TimerRules.LEAST_MS, endsAt = 10L), saved)
        assertEquals(Timer(TimerRules.MOST_MS, leftMs = 10L), Timer(TimerRules.MOST_MS * 3, leftMs = 10L).let(TimerRules::tidy))
    }
}
