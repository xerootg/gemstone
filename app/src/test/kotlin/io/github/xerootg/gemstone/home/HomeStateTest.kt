package io.github.xerootg.gemstone.home

import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeStateTest {
    // Hands out one frame per turn of the event loop, so a test can stop an animation part way.
    private class StepClock : MonotonicFrameClock {
        private var nanos = 0L
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            yield()
            nanos += 16_666_667L
            return onFrame(nanos)
        }
    }

    @Test
    fun settledBehindTheMenuIsClosed() = runBlocking {
        val state = HomeState()
        assertFalse(state.quickListOpen)
        state.reveal.snapTo(1f)
        state.reveal.snapTo(0f)
        assertFalse(state.quickListOpen)
    }

    @Test
    fun heldPartWayIsOpen() = runBlocking {
        val state = HomeState()
        state.reveal.snapTo(0.4f)
        assertTrue(state.quickListOpen)
    }

    @Test
    fun aCloseCutShortStillReadsOpen() = runBlocking(StepClock()) {
        val state = HomeState()
        state.reveal.snapTo(1f)
        val closing = launch { state.close() }
        repeat(4) { yield() }
        closing.cancel()
        closing.join()
        assertEquals(0f, state.reveal.targetValue)
        assertTrue(state.reveal.value > 0f && state.reveal.value < 1f)
        assertTrue(state.quickListOpen)
    }

    // How many frames [run] takes on the step clock.
    private suspend fun framesOf(run: suspend () -> Unit): Int {
        var frames = 0
        val clock = object : MonotonicFrameClock {
            private var nanos = 0L
            override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
                frames++
                nanos += 16_666_667L
                return onFrame(nanos)
            }
        }
        kotlinx.coroutines.withContext(clock) { run() }
        return frames
    }

    @Test
    fun aSwitchFromRestTakesTheWholeTimeAndOneFromNearTheEndLittle() = runBlocking {
        val state = HomeState()
        val whole = framesOf { state.open() }
        assertEquals(1f, state.reveal.value)
        assertTrue("about a whole switch: $whole", whole in 29..32)
        state.reveal.snapTo(0.9f)
        val rest = framesOf { state.open() }
        assertTrue("about a tenth of it, never under the floor: $rest", rest in 6..8)
        state.reveal.snapTo(0.5f)
        val half = framesOf { state.close() }
        assertEquals(0f, state.reveal.value)
        assertTrue("about half: $half", half in 14..17)
    }
}

