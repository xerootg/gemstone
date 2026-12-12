package io.github.xerootg.gemstone.media

import android.app.Application
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

/**
 * Many rows asking for one cover share one load, and it is called off only when the last of
 * them is. The source's lookup stands in for the slow part, so the test can hold it open.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ArtworkSharingTest {
    private val lookups = AtomicInteger()
    private val started = Channel<Unit>(Channel.UNLIMITED)
    private val calledOff = Channel<Unit>(Channel.UNLIMITED)
    private val answer = CompletableDeferred<Unit>()

    private val artwork = Artwork(
        RuntimeEnvironment.getApplication(),
        emptyFlow(),
        emptyFlow(),
        resolve = { _, _ ->
            lookups.incrementAndGet()
            started.send(Unit)
            try {
                answer.await()
                null
            } catch (e: CancellationException) {
                calledOff.trySend(Unit)
                throw e
            }
        },
        OkHttpClient(),
    )

    private val cover = LateAddress.art("source", "cover")

    @Test
    fun oneRowLeavingDoesNotCallOffALoadAnotherAwaits() = runBlocking {
        val first = async(start = CoroutineStart.UNDISPATCHED) { artwork.load(cover, 100) }
        val second = async(start = CoroutineStart.UNDISPATCHED) { artwork.load(cover, 100) }
        withTimeout(WAIT) { started.receive() }
        first.cancel()
        delay(100)
        assertTrue(calledOff.tryReceive().isFailure)
        answer.complete(Unit)
        assertNull(withTimeout(WAIT) { second.await() })
        assertEquals(1, lookups.get())
    }

    @Test
    fun theLastRowLeavingCallsTheLoadOffAndARowBackStartsAgain() = runBlocking {
        val only = async(start = CoroutineStart.UNDISPATCHED) { artwork.load(cover, 100) }
        withTimeout(WAIT) { started.receive() }
        only.cancel()
        withTimeout(WAIT) { calledOff.receive() }
        // Back in view: a load of its own, not one joined to the load called off.
        val back = async(start = CoroutineStart.UNDISPATCHED) { artwork.load(cover, 100) }
        withTimeout(WAIT) { started.receive() }
        assertEquals(2, lookups.get())
        answer.complete(Unit)
        assertNull(withTimeout(WAIT) { back.await() })
    }

    private companion object {
        const val WAIT = 5_000L
    }
}
