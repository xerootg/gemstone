package io.github.xerootg.gemstone.net

import io.github.xerootg.gemstone.media.SourceTrouble
import io.github.xerootg.gemstone.sources.CALL_SECONDS
import io.github.xerootg.gemstone.sources.CONNECT_SECONDS
import io.github.xerootg.gemstone.sources.READ_SECONDS
import io.github.xerootg.gemstone.sources.fetch
import io.github.xerootg.gemstone.sources.sourceHttpClient
import io.github.xerootg.gemstone.sources.sourceTroubleOf
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

class NetworkGateTest {
    private lateinit var server: MockWebServer
    private val network = FakeNetwork()

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun stop() = server.shutdown()

    private fun get(client: okhttp3.OkHttpClient): String = runBlocking {
        client.fetch(Request.Builder().url(server.url("/")).build()) { it.body!!.string() }
    }

    @Test
    fun withNoNetworkNothingIsTriedAndTheFailureSaysOffline() {
        network.reach.value = Reach.None
        val started = System.nanoTime()
        val error = try {
            get(gatedClient(network))
            null
        } catch (e: IOException) {
            e
        }
        assertTrue(error is NoNetwork)
        assertEquals(0, server.requestCount)
        // At once, not after a timeout.
        assertTrue(System.nanoTime() - started < TimeUnit.SECONDS.toNanos(1))
        assertEquals(SourceTrouble.Offline, sourceTroubleOf(error!!))
        assertTrue(neverLeft(error))
    }

    @Test
    fun aLocalNetworkStillReachesAServerAtHome() {
        network.reach.value = Reach.Local
        server.enqueue(MockResponse().setBody("hello"))
        assertEquals("hello", get(gatedClient(network)))
    }

    @Test
    fun aServiceOnTheInternetIsNotTriedOverALocalNetworkOnly() {
        network.reach.value = Reach.Local
        try {
            get(gatedClient(network).internetOnly(network))
            fail("it went out")
        } catch (e: NoInternet) {
            assertEquals(SourceTrouble.Offline, sourceTroubleOf(e))
        }
        assertEquals(0, server.requestCount)
        network.reach.value = Reach.Internet
        server.enqueue(MockResponse().setBody("hello"))
        assertEquals("hello", get(gatedClient(network).internetOnly(network)))
    }

    @Test
    fun everyCallIsHeldToBoundedTimes() {
        val client = sourceHttpClient(network)
        assertEquals(TimeUnit.SECONDS.toMillis(CONNECT_SECONDS).toInt(), client.connectTimeoutMillis)
        assertEquals(TimeUnit.SECONDS.toMillis(READ_SECONDS).toInt(), client.readTimeoutMillis)
        assertEquals(TimeUnit.SECONDS.toMillis(CALL_SECONDS).toInt(), client.callTimeoutMillis)
        // The internet-only one keeps them.
        assertEquals(client.callTimeoutMillis, client.internetOnly(network).callTimeoutMillis)
    }

    @Test
    fun aServerThatNeverAnswersEndsTheCallWithinItsTime() {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val client = sourceHttpClient(network).newBuilder().callTimeout(1, TimeUnit.SECONDS).build()
        val started = System.nanoTime()
        try {
            get(client)
            fail("it answered")
        } catch (e: IOException) {
            assertEquals(SourceTrouble.Unreachable, sourceTroubleOf(e))
            // A timeout may come after the request left, so it is never counted as never sent.
            assertFalse(neverLeft(e))
        }
        assertTrue(System.nanoTime() - started < TimeUnit.SECONDS.toNanos(3))
    }

    @Test
    fun onlyFailuresBeforeAnythingLeftCountAsNeverSent() {
        assertTrue(neverLeft(ConnectException("refused")))
        assertTrue(neverLeft(IOException("wrapped", NoNetwork())))
        assertFalse(neverLeft(SocketTimeoutException("timeout")))
        assertFalse(neverLeft(IOException("connection reset")))
    }
}
