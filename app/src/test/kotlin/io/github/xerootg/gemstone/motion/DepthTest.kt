package io.github.xerootg.gemstone.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DepthTest {
    // 29 frames at 60 per second.
    private val phase = 29 * 1000 / 60

    @Test
    fun aWholePhaseMoveFollowsThePhase() {
        val move = Move(Away(z = 300f))
        assertEquals(0f, moveProgress(0f, phase, move), 0.001f)
        assertEquals(0.5f, moveProgress(0.5f, phase, move), 0.02f)
        assertEquals(1f, moveProgress(1f, phase, move), 0.001f)
    }

    @Test
    fun aDelayedMoveWaitsThenRunsItsOwnLength() {
        // Waits 13 frames, then runs over 16, as the section strip does.
        val move = Move(Away(scale = 0.2f), delay = 13, frames = 16)
        assertEquals(0f, moveProgress(12f / 29f, phase, move), 0.001f)
        assertEquals(0.5f, moveProgress(21f / 29f, phase, move), 0.05f)
        assertEquals(1f, moveProgress(1f, phase, move), 0.001f)
    }

    @Test
    fun jumps() {
        assertEquals(1f, moveProgress(0f, phase, Move.Vanish), 0f)
        assertEquals(0f, moveProgress(0.99f, phase, Move.AtEnd), 0f)
        assertEquals(1f, moveProgress(1f, phase, Move.AtEnd), 0f)
    }

    @Test
    fun depthIsWhatMovesAndScaleFollowsFromIt() {
        val away = Away(z = -300f)
        val half = Depth.at(away, 0.5f)
        assertEquals(-150f, half.z, 0.001f)
        assertEquals(1000f / 850f, half.scale, 0.0001f)
        assertEquals(1f, Depth.at(away, 0f).scale, 0f)
        assertEquals(1000f / 700f, Depth.at(away, 1f).scale, 0.0001f)
    }

    @Test
    fun aPartRushingTowardTheViewerSwellsAtTheEnd() {
        val away = Away(z = -300f)
        val early = Depth.at(away, 0.1f).scale - Depth.at(away, 0f).scale
        val late = Depth.at(away, 1f).scale - Depth.at(away, 0.9f).scale
        assertTrue("grows $early first, $late last", late > early * 1.5f)
    }

    @Test
    fun anExtraScaleGrowsInProportionAndOffsetAndOpacityInALine() {
        val away = Away(x = 20f, y = 10f, z = 0f, scale = 0.25f, opacity = 0.4f)
        val half = Depth.at(away, 0.5f)
        assertEquals(0.5f, half.scale, 0.0001f)
        assertEquals(10f, half.x, 0f)
        assertEquals(5f, half.y, 0f)
        assertEquals(0.7f, half.alpha, 0.0001f)
    }

    private fun scope(phase: Phase, progress: Float, run: Float = progress, waiting: Boolean = false, millis: Int = phase(29), runMillis: Int = millis) =
        TransitionScope(phase, { progress }, phaseMillis = millis, runProgress = { run }, runMillis = runMillis, waiting = { waiting })

    private fun phase(frames: Int) = frames * 1000 / 60

    @Test
    fun aPartWithNoMoveHoldsStillAtRest() {
        assertNull(Moves().placement(scope(Phase.ExitForward, 0.5f)))
        assertNull(Moves(enterForward = Move(Away(z = 300f))).placement(scope(Phase.Idle, 1f)))
    }

    @Test
    fun whileItsScreenWaitsHiddenEveryPartButAnEarlyOneIsHidden() {
        val late = Moves(enterBack = Move(Away(opacity = 0.4f)))
        val early = Moves(enterBack = Move(Away(), frames = 19, early = true))
        // The whole return is 33 frames: 19 waiting, then 14 of this screen's own.
        val waiting = scope(Phase.EnterBack, 0f, run = 10f / 33f, waiting = true, millis = phase(14), runMillis = phase(33))
        assertEquals(0f, late.placement(waiting)!!.alpha, 0f)
        assertEquals(0f, Moves().placement(waiting)!!.alpha, 0f)
        // The early part is already half way through its fade, timed from the start of the return.
        val partway = early.placement(waiting)!!.alpha
        assertTrue("early part at $partway", partway > 0.3f && partway < 1f)
        // Once the wait is over the late part shows at part strength and rises from there.
        val started = scope(Phase.EnterBack, 0f, run = 19f / 33f, millis = phase(14), runMillis = phase(33))
        assertEquals(0.4f, late.placement(started)!!.alpha, 0.001f)
        assertEquals(1f, early.placement(started)!!.alpha, 0.001f)
    }

    @Test
    fun aPartIsHiddenWhileWaitingOrHeldBackAndNotOnceItShows() {
        // Held back 40 frames into a 60-frame arrival, as a list that waits before it rises.
        val held = Moves(enterForward = Move(Away(y = 20f), delay = 40))
        assertTrue(held.hiddenIn(scope(Phase.EnterForward, 30f / 60f, millis = phase(60))))
        assertFalse(held.hiddenIn(scope(Phase.EnterForward, 50f / 60f, millis = phase(60))))
        // Waiting hidden on a return, but an early part can already be used.
        val waiting = scope(Phase.EnterBack, 0f, run = 10f / 33f, waiting = true, millis = phase(14), runMillis = phase(33))
        assertTrue(Moves().hiddenIn(waiting))
        assertFalse(Moves(enterBack = Move(Away(), frames = 19, early = true)).hiddenIn(waiting))
        // At rest nothing is hidden.
        assertFalse(held.hiddenIn(scope(Phase.Idle, 1f)))
    }
}
