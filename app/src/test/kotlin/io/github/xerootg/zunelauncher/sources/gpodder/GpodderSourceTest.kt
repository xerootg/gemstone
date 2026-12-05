package io.github.xerootg.zunelauncher.sources.gpodder

import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.sources.feeds.FeedCanned
import io.github.xerootg.zunelauncher.sources.feeds.FeedFetcher
import io.github.xerootg.zunelauncher.sources.feeds.FeedSource
import io.github.xerootg.zunelauncher.sources.feeds.FeedStore
import io.github.xerootg.zunelauncher.sources.feeds.MemoryBlobs
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class GpodderSourceTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
    private val feeds = FeedSource(FeedStore(MemoryBlobs(), MemoryBlobs()) { 0 }, FeedFetcher(http, FeedCanned.parser()), {})

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun stop() = server.shutdown()

    private fun source(signedIn: Boolean = true) =
        GpodderSource("gpodder-1", GpodderClient(http, server.url("/"), "ann", "pw", "phone").takeIf { signedIn }, feeds, "Phone", {})

    @Test
    fun aRoundStartsOnItsOwnOnceSignedInAndTroubleShowsAndClears() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200))
        server.enqueue(MockResponse().setResponseCode(200))
        server.enqueue(MockResponse().setResponseCode(503))
        val sync = source()
        waitFor { sync.access.value.trouble != null }
        assertEquals(SourceTrouble.Failed, sync.access.value.trouble)

        server.enqueue(MockResponse().setBody("""{"add":[],"remove":[],"timestamp":1}"""))
        server.enqueue(MockResponse().setBody("""{"actions":[],"timestamp":1}"""))
        sync.retry()
        waitFor { sync.access.value.trouble == null }
        assertNull(sync.access.value.trouble)
        sync.close()
    }

    @Test
    fun withoutASignInItIsSignedOutAndAsksNothing() {
        val sync = source(signedIn = false)
        assertEquals(SourceTrouble.SignedOut, sync.access.value.trouble)
        sync.retry()
        assertEquals(0, server.requestCount)
        sync.close()
    }

    private suspend fun waitFor(check: () -> Boolean) {
        repeat(200) {
            if (check()) return
            delay(50)
        }
        assertTrue("timed out waiting", check())
    }
}
