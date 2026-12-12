package io.github.xerootg.gemstone.music

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BackdropRetryTest {
    @Test
    fun noTryIsMadeWhileTheLauncherIsNotOnShow() = runTest {
        val started = MutableStateFlow(true)
        var tries = 0
        var answer: String? = null
        val result = async { retried(started, intervalMs = 1_000) { tries++; answer } }

        advanceTimeBy(1_001)
        assertEquals(1, tries)

        // Another app in front: however long it stays, nothing more is asked.
        started.value = false
        advanceTimeBy(60_000)
        assertEquals(1, tries)
        assertFalse(result.isCompleted)

        // Back on show: the waiting try is made at once and its answer kept.
        answer = "picture"
        started.value = true
        runCurrent()
        assertEquals(2, tries)
        assertTrue(result.isCompleted)
        assertEquals("picture", result.await())
    }

    @Test
    fun onShowItKeepsTryingAtTheInterval() = runTest {
        var tries = 0
        val result = async { retried(MutableStateFlow(true), intervalMs = 1_000) { tries++; if (tries == 3) "picture" else null } }
        advanceTimeBy(2_500)
        assertEquals(2, tries)
        assertEquals("picture", result.await())
        assertEquals(3, tries)
    }
}
