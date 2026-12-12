package io.github.xerootg.gemstone.media

import android.app.Application
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceUtil
import androidx.media3.datasource.DataSpec
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The player's network reads follow a redirect anywhere, but take a stream's sign-in only along the same server. */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class StreamHttpTest {
    private lateinit var server: MockWebServer
    private lateinit var elsewhere: MockWebServer
    private val http = streamHttp(OkHttpClient())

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

    // Opens the stream as the late-address resolver hands it over: the address and the source's headers.
    private fun play(path: String): String {
        val spec = DataSpec(Uri.parse(server.url(path).toString())).withAdditionalHeaders(mapOf("x-api-key" to "k", "Authorization" to "MediaBrowser Token=\"t\""))
        val source = http.createDataSource()
        return try {
            source.open(spec)
            String(DataSourceUtil.readToEnd(source))
        } finally {
            source.close()
        }
    }

    @Test
    fun aRedirectOnTheSameServerKeepsTheSignIn() {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/api/assets/1/video/playback"))
        server.enqueue(MockResponse().setBody("video"))
        assertEquals("video", play("/api/assets/1/playback"))
        server.takeRequest()
        val followed = server.takeRequest()
        assertEquals("k", followed.getHeader("x-api-key"))
        assertEquals("MediaBrowser Token=\"t\"", followed.getHeader("Authorization"))
    }

    @Test
    fun aRedirectToAnotherServerStillPlaysButWithoutTheSignIn() {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", elsewhere.url("/bucket/song.flac").toString()))
        elsewhere.enqueue(MockResponse().setBody("music"))
        assertEquals("music", play("/Audio/1/universal"))
        val there = elsewhere.takeRequest()
        assertNull(there.getHeader("x-api-key"))
        assertNull(there.getHeader("Authorization"))
    }
}
