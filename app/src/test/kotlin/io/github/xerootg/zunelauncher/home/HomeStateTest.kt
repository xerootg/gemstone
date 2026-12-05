package io.github.xerootg.zunelauncher.home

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
}
