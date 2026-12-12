package io.github.xerootg.gemstone.sources.gpodder

import io.github.xerootg.gemstone.sources.signInStaysHome
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class GpodderClientTest {
    private lateinit var server: MockWebServer
    private lateinit var elsewhere: MockWebServer

    // The client the sources hand over follows redirects to other servers, as streams need.
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build().signInStaysHome()

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
        elsewhere = MockWebServer().apply { start() }
    }

    @After
    fun stop() {
        server.shutdown()
        elsewhere.shutdown()
    }

    @Test
    fun theSessionCookieNeverFollowsARedirectToAnotherServer() {
        val client = GpodderClient(http, server.url("/"), "ann", "pw", "phone")
        server.enqueue(MockResponse().addHeader("Set-Cookie", "sessionid=s; Path=/"))
        runBlocking { client.login() }
        // Another port on the same host, which the cookie alone would match.
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", elsewhere.url("/api/2/subscriptions/ann/phone.json")))
        elsewhere.enqueue(MockResponse().setBody("""{"add":[],"remove":[],"timestamp":1}"""))
        assertThrows(GpodderException::class.java) { runBlocking { client.subscriptions(0) } }
        assertEquals(0, elsewhere.requestCount)
        server.takeRequest()
        assertTrue(server.takeRequest().getHeader("Cookie").orEmpty().contains("sessionid=s"))
    }
}
