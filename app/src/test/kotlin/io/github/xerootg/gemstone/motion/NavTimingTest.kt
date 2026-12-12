package io.github.xerootg.gemstone.motion

import org.junit.Assert.assertEquals
import org.junit.Test

/** How one transition's clock is shared between the leaving and the arriving screen. */
class NavTimingTest {
    private val from = NavEntry(0, "from", null)
    private val to = NavEntry(1, "to", null)

    @Test
    fun anOrdinaryMoveSharesOneClock() {
        val run = GemNavigator.Running(from, to, forward = true, fadeUp = false, millis = GemMotion.Forward)
        assertEquals(GemMotion.Forward, run.totalMillis)
        assertEquals(1f, run.leaveEnd, 0f)
        assertEquals(0f, run.arriveStart, 0f)
    }

    @Test
    fun aReturnThatFadesUpWaitsForTheLeavingScreen() {
        val run = GemNavigator.Running(from, to, forward = false, fadeUp = true, millis = GemMotion.Back)
        assertEquals(GemMotion.Back + GemMotion.HomeFadeIn, run.totalMillis)
        assertEquals(GemMotion.Back.toFloat() / run.totalMillis, run.arriveStart, 0.0001f)
        assertEquals(run.leaveEnd, run.arriveStart, 0f)
    }

    @Test
    fun aSettlingArrivalRunsOnAfterTheLeavingScreenIsDone() {
        val genre = ScreenMotion.GenrePage.timing
        val run = GemNavigator.Running(from, to, forward = true, fadeUp = false, millis = genre.forward, settle = genre.settle)
        assertEquals(GemMotion.frames(54), run.totalMillis)
        // The leaving screen and the header word are done after 39 frames; the arrival starts at once.
        assertEquals(genre.forward.toFloat() / run.totalMillis, run.leaveEnd, 0.0001f)
        assertEquals(0f, run.arriveStart, 0f)
    }

    @Test
    fun goingBackFromASettlingScreenDoesNotSettle() {
        val run = GemNavigator.Running(from, to, forward = false, fadeUp = false, millis = GemMotion.Back, settle = GemMotion.frames(15))
        assertEquals(GemMotion.Back, run.totalMillis)
        assertEquals(1f, run.leaveEnd, 0f)
    }
}
