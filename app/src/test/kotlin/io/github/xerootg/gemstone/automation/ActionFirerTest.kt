package io.github.xerootg.gemstone.automation

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Firings run on a test dispatcher, so nothing here waits on the clock: [TestScope.runCurrent]
 * runs whatever is ready now, and virtual time only moves when a test moves it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ActionFirerTest {
    private val scope = TestScope(StandardTestDispatcher())

    private class Counting(val answer: suspend () -> Fired) : ActionProvider {
        override val id = "test"
        val fired = AtomicInteger()
        val readBack = AtomicInteger()
        override suspend fun actions() = Listing.Listed(emptyList())
        override suspend fun fire(request: FireRequest): Fired {
            fired.incrementAndGet()
            return answer()
        }
        override suspend fun afterFire(request: FireRequest, result: Fired) {
            readBack.incrementAndGet()
        }
    }

    private val action = AutomationAction("test:a", "a", "thing", Risk.Plain, "send")
    private fun request() = (tap(action) as Tap.Fire).request

    private fun shown(firer: ActionFirer) = firer.feedback.value[action.id]

    @Test
    fun aFailedActionIsSentOnceAndNeverAgain() {
        val provider = Counting { Fired.Failed("may or may not have arrived: timed out") }
        val firer = ActionFirer(scope, showMillis = 60_000) { listOf(provider) }
        assertTrue(firer.fire(request()))
        scope.runCurrent()
        val shown = shown(firer)!!
        assertFalse(shown.sending)
        assertTrue(shown.failed)
        assertEquals("may or may not have arrived: timed out", shown.line)
        // Everything it will ever do, the line's expiry included.
        scope.advanceUntilIdle()
        assertEquals(1, provider.fired.get())
        assertEquals(1, provider.readBack.get())
        assertNull(shown(firer))
    }

    @Test
    fun aFiringThatNeverEndsIsCalledOffAndSaysSo() {
        val provider = Counting { CompletableDeferred<Fired>().await() }
        val firer = ActionFirer(scope, showMillis = 60_000, limitMillis = 5_000) { listOf(provider) }
        assertTrue(firer.fire(request()))
        scope.runCurrent()
        assertTrue(shown(firer)!!.sending)
        scope.advanceTimeBy(5_001)
        val shown = shown(firer)!!
        assertFalse(shown.sending)
        assertEquals(ActionFirer.NO_ANSWER, shown.line)
        assertEquals(action, shown.action)
        scope.advanceUntilIdle()
        assertEquals(1, provider.fired.get())
    }

    @Test
    fun aProviderThatThrowsIsNotAskedAgain() {
        val provider = Counting { throw IllegalStateException("boom") }
        val firer = ActionFirer(scope, showMillis = 60_000) { listOf(provider) }
        assertTrue(firer.fire(request()))
        scope.runCurrent()
        assertEquals(ActionFirer.UNKNOWN, shown(firer)!!.line)
        scope.advanceUntilIdle()
        assertEquals(1, provider.fired.get())
    }

    @Test
    fun aDoubleTapWhileSendingSendsOnce() {
        val release = CompletableDeferred<Unit>()
        val provider = Counting {
            release.await()
            Fired.Done()
        }
        val firer = ActionFirer(scope, showMillis = 60_000) { listOf(provider) }
        assertTrue(firer.fire(request()))
        assertFalse(firer.fire(request()))
        // Turned away while the request is actually out, not only before it has started.
        scope.runCurrent()
        assertEquals(1, provider.fired.get())
        assertFalse(firer.fire(request()))
        assertTrue(shown(firer)!!.sending)
        release.complete(Unit)
        scope.runCurrent()
        assertEquals("done", shown(firer)!!.line)
        assertEquals(1, provider.fired.get())
        // Once it is over, a new tap is a new action.
        assertTrue(firer.fire(request()))
        scope.runCurrent()
        assertEquals(2, provider.fired.get())
    }

    @Test
    fun tapsFromManyThreadsAtOnceSendOnce() {
        // The firing itself only runs when the test lets it, so every tap in a round lands
        // while the first one's request is still to go.
        val provider = Counting { Fired.Done() }
        val firer = ActionFirer(scope, showMillis = 60_000) { listOf(provider) }
        repeat(ROUNDS) { round ->
            val start = CyclicBarrier(TAPPERS)
            val sent = AtomicInteger()
            (1..TAPPERS).map {
                thread {
                    start.await()
                    if (firer.fire(request())) sent.incrementAndGet()
                }
            }.forEach { it.join() }
            assertEquals(1, sent.get())
            scope.runCurrent()
            assertEquals(round + 1, provider.fired.get())
        }
    }

    @Test
    fun anActionWithNoProviderIsNotSent() {
        val firer = ActionFirer(scope) { emptyList() }
        assertFalse(firer.fire(request()))
        assertEquals(ActionFirer.NO_PROVIDER, shown(firer)?.line)
        // Numbered and named like any failure, so the page's failure menu can ask about it.
        assertEquals(1L, shown(firer)?.firing)
        assertEquals(action, shown(firer)?.action)
        assertEquals(1L, firer.latest)
    }

    private companion object {
        const val TAPPERS = 8
        const val ROUNDS = 50
    }
}
