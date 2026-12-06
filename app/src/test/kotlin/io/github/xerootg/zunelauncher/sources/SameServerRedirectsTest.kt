package io.github.xerootg.zunelauncher.sources

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class SameServerRedirectsTest {
    private lateinit var server: MockWebServer
    private lateinit var elsewhere: MockWebServer
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build().sameServerOnly()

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

    private fun get(path: String) = http.newCall(Request.Builder().url(server.url(path)).header("x-api-key", "k").build()).execute().use { it.code to it.body?.string() }

    @Test
    fun aRedirectOnTheSameServerIsFollowedWithItsKey() {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/api/assets/x/original"))
        server.enqueue(MockResponse().setBody("picture"))
        assertEquals(200 to "picture", get("/api/assets/x/thumbnail"))
        server.takeRequest()
        assertEquals("k", server.takeRequest().getHeader("x-api-key"))
    }

    @Test
    fun aRedirectToAnotherServerIsNotFollowedSoTheKeyStays() {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", elsewhere.url("/login").toString()))
        // Another port on the same host is another server too.
        assertEquals(302, get("/api/albums").first)
        assertEquals(0, elsewhere.requestCount)
    }
}
