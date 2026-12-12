package io.github.xerootg.gemstone.automation

import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.io.IOException
import java.io.InterruptedIOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.util.Collections
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/**
 * What [timed] limits, and how, and how the send client moves on to a name's next address. A name
 * with two addresses, the first of which never answers, fails there as its socket's connect limit
 * running out, at once, so nothing waits on the machine's clock; the deadline runs on a clock that
 * moves only when a test moves it.
 */
class LimitsTest {
    // Only stops a test that hangs.
    @get:Rule
    val hang: Timeout = Timeout.seconds(30)

    private val silent = InetAddress.getByAddress("two.test", byteArrayOf(127, 0, 0, 2))
    private val answering = InetAddress.getByAddress("two.test", byteArrayOf(127, 0, 0, 1))
    private val alsoSilent = InetAddress.getByAddress("two.test", byteArrayOf(127, 0, 0, 3))

    // The addresses "two.test" has, in the order it gives them.
    @Volatile private var twoTest = listOf(silent, answering)

    private val server = MockWebServer().apply {
        enqueue(MockResponse().setBody("hello"))
        start(answering, 0)
    }

    // Each connect as it was asked for: where to, and within how long.
    private val connects: MutableList<Pair<InetAddress, Int>> = Collections.synchronizedList(ArrayList())

    private val sockets = object : SocketFactory() {
        override fun createSocket(): Socket = object : Socket() {
            override fun connect(endpoint: SocketAddress, timeout: Int) {
                val address = (endpoint as InetSocketAddress).address
                connects += address to timeout
                if (address == silent || address == alsoSilent) throw SocketTimeoutException("connect timed out")
                super.connect(endpoint, timeout)
            }
        }

        override fun createSocket(host: String, port: Int): Socket = unused()

        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket = unused()

        override fun createSocket(host: InetAddress, port: Int): Socket = unused()

        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket = unused()

        private fun unused(): Nothing = throw UnsupportedOperationException("OkHttp connects an unconnected socket")
    }

    // How many times "two.test" was looked up, and what to do after each lookup.
    @Volatile private var lookups = 0

    @Volatile private var afterLookup: () -> Unit = {}

    private val dns = object : Dns {
        override fun lookup(hostname: String) =
            if (hostname == "two.test") twoTest.also { lookups++; afterLookup() } else Dns.SYSTEM.lookup(hostname)
    }

    private val http = ActionHttp(
        OkHttpClient.Builder()
            .dns(dns)
            .socketFactory(sockets)
            .build(),
        HandTime(),
    )

    @After
    fun stop() {
        server.shutdown()
    }

    private val twoTestUrl get() = server.url("/").newBuilder().host("two.test").build()

    private fun read(deadline: Deadline, connect: Long): String =
        timed(http.read, deadline, connect).newCall(Request.Builder().url(twoTestUrl).build()).execute().use { it.body!!.string() }

    // An action as the send client makes it: a POST.
    private fun send(client: OkHttpClient = http.send): String =
        client.newCall(Request.Builder().url(twoTestUrl).post("{}".toRequestBody()).build()).execute().use { it.body!!.string() }

    @Test
    fun aReadReachesTheNextAddressWhenTheFirstNeverConnects() {
        assertEquals("hello", read(Deadline(10_000, http.time), connect = 3000))
        assertEquals(listOf(silent to 3000, answering to 3000), connects.toList())
    }

    @Test
    fun noSocketIsGivenLongerToConnectThanTheDeadlineHasLeft() {
        read(Deadline(2000, http.time), connect = 3000)
        assertEquals(listOf(2000, 2000), connects.map { it.second })
    }

    @Test
    fun theDeadlineAlsoEndsAWaitInAnInterceptorTheClientAlreadyHad() {
        // As the shared gate waits for a turn: until a turn comes or the call is cancelled.
        val waiting = CountDownLatch(1)
        val turnless = OkHttpClient.Builder()
            .addInterceptor { chain ->
                waiting.countDown()
                while (!chain.call().isCanceled()) Thread.sleep(1)
                throw IOException("Canceled")
            }
            .build()
        val time = HandTime()
        val call = timed(turnless, Deadline(5000, time)).newCall(Request.Builder().url(server.url("/")).build())
        val failure = CompletableFuture<IOException>()
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                failure.complete(e)
            }

            override fun onResponse(call: Call, response: Response) {
                response.close()
            }
        })
        waiting.await()
        time.advance(5000)
        assertTrue(failure.get() is InterruptedIOException)
    }

    @Test
    fun anActionReachesTheNextAddressWhenTheFirstNeverConnects() {
        assertEquals("hello", send())
        assertEquals(listOf(silent, answering), connects.map { it.first })
        assertEquals(1, server.requestCount)
    }

    @Test
    fun anActionIsTriedAtEachAddressOnceAndNoMore() {
        twoTest = listOf(silent, alsoSilent)
        val failure = runCatching { send() }.exceptionOrNull()
        assertEquals(Failure.Unreachable, failureOf(failure!!, sent = true))
        assertEquals(listOf(silent, alsoSilent), connects.map { it.first })
    }

    @Test
    fun anActionThatFailedOnItsWayIsNotTriedAtTheNextAddress() {
        twoTest = listOf(answering, silent)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
        }
        val failure = runCatching { send() }.exceptionOrNull()
        assertEquals(Failure.Dropped, failureOf(failure!!, sent = true))
        assertEquals(listOf(answering), connects.map { it.first })
        assertEquals(1, server.requestCount)
    }

    @Test
    fun anActionStillGoesToTheAddressARacesLoserWasCancelledAt() {
        // A read reaches the address that works and is cancelled while it waits for the answer,
        // as a race's loser is; OkHttp then puts that address after the other.
        twoTest = listOf(answering, silent)
        val arrived = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "GET") {
                    arrived.countDown()
                    release.await()
                }
                return MockResponse().setBody("hello")
            }
        }
        val loser = http.read.newCall(Request.Builder().url(twoTestUrl).build())
        val lost = CompletableFuture<IOException>()
        loser.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                lost.complete(e)
            }

            override fun onResponse(call: Call, response: Response) {
                response.close()
            }
        })
        arrived.await()
        loser.cancel()
        lost.get()
        release.countDown()
        connects.clear()
        assertEquals("hello", send())
        assertEquals(listOf(answering), connects.map { it.first })
    }

    @Test
    fun aBoundActionTriesEachAddressTheBoundNetworkGives() {
        // The phone's own resolver knows only the silent address; the network bound to knows both.
        twoTest = listOf(silent)
        val both = object : Dns {
            override fun lookup(hostname: String) = if (hostname == "two.test") listOf(silent, answering) else Dns.SYSTEM.lookup(hostname)
        }
        val bound = Binding { builder -> builder.dns(both) }
        assertEquals("hello", send(timed(http.send, Deadline(10_000, http.time), connect = 3000, binding = bound)))
        assertEquals(listOf(silent, answering), connects.map { it.first })
    }

    @Test
    fun aBodyStillBeingReadEndsWithTheDeadline() {
        // The headers come at once and the body a byte a second, so it is still being read.
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setBody("hello").throttleBody(1, 1, TimeUnit.SECONDS)
        }
        val time = HandTime()
        val response = timed(http.read, Deadline(5000, time)).newCall(Request.Builder().url(server.url("/")).build()).execute()
        val failure = CompletableFuture.supplyAsync { runCatching { response.body!!.string() }.exceptionOrNull() }
        time.advance(5000)
        assertTrue(failure.get() is InterruptedIOException)
    }

    @Test
    fun theLimitIsLetGoOnceTheBodyIsClosed() {
        val time = HandTime()
        timed(http.read, Deadline(5000, time)).newCall(Request.Builder().url(server.url("/")).build()).execute().use { it.body!!.string() }
        assertNull(time.soonest())
    }

    @Test
    fun anActionKeepsTheAddressesItFirstLookedUp() {
        // Asked again, the name would give the working address first and the silent one second,
        // so a try that looked it up again would go to the silent address a second time.
        afterLookup = { twoTest = listOf(answering, silent) }
        assertEquals("hello", send())
        assertEquals(listOf(silent, answering), connects.map { it.first })
        assertEquals(1, lookups)
    }
}
