package io.github.xerootg.zunelauncher.automation

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ActionFirerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun stop() = scope.cancel()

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

    private fun settled(firer: ActionFirer) = runBlocking {
        withTimeout(5000) { firer.feedback.first { it[action.id]?.sending == false } }[action.id]!!
    }

    @Test
    fun aFailedActionIsSentOnceAndNeverAgain() {
        val provider = Counting { Fired.Failed("may or may not have arrived: timed out") }
        val firer = ActionFirer(scope, showMillis = 60_000) { listOf(provider) }
        assertTrue(firer.fire(request()))
        val shown = settled(firer)
        assertTrue(shown.failed)
        assertEquals("may or may not have arrived: timed out", shown.line)
        Thread.sleep(200)
        assertEquals(1, provider.fired.get())
        assertEquals(1, provider.readBack.get())
    }

    @Test
    fun aProviderThatThrowsIsNotAskedAgain() {
        val provider = Counting { throw IllegalStateException("boom") }
        val firer = ActionFirer(scope, showMillis = 60_000) { listOf(provider) }
        firer.fire(request())
        assertEquals(ActionFirer.UNKNOWN, settled(firer).line)
        Thread.sleep(200)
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
        assertFalse(firer.fire(request()))
        release.complete(Unit)
        assertEquals("done", settled(firer).line)
        assertEquals(1, provider.fired.get())
        // Once it is over, a new tap is a new action.
        assertTrue(firer.fire(request()))
        Thread.sleep(200)
        assertEquals(2, provider.fired.get())
    }

    @Test
    fun anActionWithNoProviderIsNotSent() {
        val firer = ActionFirer(scope) { emptyList() }
        assertFalse(firer.fire(request()))
        assertEquals(ActionFirer.NO_PROVIDER, firer.feedback.value[action.id]?.line)
    }
}
