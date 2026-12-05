package io.github.xerootg.zunelauncher.motion

import org.junit.Assert.assertEquals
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
}
