package io.github.xerootg.gemstone.automation

import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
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
import javax.net.SocketFactory

/**
 * What [timed] limits, and how. A name with two addresses, the first of which never answers,
 * fails there as its socket's connect limit running out, at once, so nothing waits on the
 * machine's clock; the deadline runs on a clock that moves only when a test moves it.
 */
class LimitsTest {
    // Only stops a test that hangs.
    @get:Rule
    val hang: Timeout = Timeout.seconds(30)

    private val silent = InetAddress.getByAddress("two.test", byteArrayOf(127, 0, 0, 2))
    private val answering = InetAddress.getByAddress("two.test", byteArrayOf(127, 0, 0, 1))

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
                if (address == silent) throw SocketTimeoutException("connect timed out")
                super.connect(endpoint, timeout)
            }
        }

        override fun createSocket(host: String, port: Int): Socket = unused()

        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket = unused()

        override fun createSocket(host: InetAddress, port: Int): Socket = unused()

        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket = unused()

        private fun unused(): Nothing = throw UnsupportedOperationException("OkHttp connects an unconnected socket")
    }

    private val http = ActionHttp(
        OkHttpClient.Builder()
            .dns(
                object : Dns {
                    override fun lookup(hostname: String) = if (hostname == "two.test") listOf(silent, answering) else Dns.SYSTEM.lookup(hostname)
                },
            )
            .socketFactory(sockets)
            .build(),
        HandTime(),
    )

    @After
    fun stop() {
        server.shutdown()
    }

    private fun read(deadline: Deadline, connect: Long): String {
        val url = server.url("/").newBuilder().host("two.test").build()
        return timed(http.read, deadline, connect).newCall(Request.Builder().url(url).build()).execute().use { it.body!!.string() }
    }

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
}
