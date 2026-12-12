package io.github.xerootg.gemstone.media

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

/** Server covers shown from the copies kept on the phone while their server cannot be reached. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ArtworkOfflineTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var files: CoverFiles
    private val cover = LateAddress.art("subsonic-1", "al-1")
    private val step = Artwork.step(64)

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
        files = CoverFiles(folder.newFolder("covers"))
    }

    @After
    fun stop() = server.shutdown()

    // Covers as a source hands them out: an address made on the phone, with no call to make it.
    private fun artwork(http: OkHttpClient = OkHttpClient()) = Artwork(
        RuntimeEnvironment.getApplication(),
        emptyFlow(),
        emptyFlow(),
        { _, _ -> Stream(server.url("/cover/al-1").toString()) },
        http,
        files,
    )

    private fun png(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun picture(bytes: ByteArray) = MockResponse().setBody(Buffer().write(bytes)).setHeader("Content-Type", "image/png")

    @Test
    fun aKeptCoverShowsAtOnceWhileItsServerDoesNotAnswer() = runBlocking {
        files.write(cover, step, png(Color.RED))
        // The server takes the connection and never answers.
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val art = artwork(OkHttpClient.Builder().callTimeout(2, TimeUnit.SECONDS).build())
        val began = System.nanoTime()
        val shown = art.load(cover, 64)!!
        assertTrue((System.nanoTime() - began) / 1_000_000 < 1_000)
        assertEquals(Color.RED, shown.asAndroidBitmap().getPixel(10, 10))

        // The server is asked afterwards; its silence has the cover asked again once the network is back.
        assertTrue(server.takeRequest(5, TimeUnit.SECONDS) != null)
        withTimeout(5_000) {
            while (art.versions.value[cover] != 1) {
                art.reconnected()
                delay(50)
            }
        }

        // Back, the server gives a new cover: it is kept and replaces the one shown.
        server.enqueue(picture(png(Color.BLUE)))
        assertEquals(Color.RED, art.load(cover, 64)!!.asAndroidBitmap().getPixel(10, 10))
        withTimeout(5_000) { art.versions.first { (it[cover] ?: 0) >= 2 } }
        assertEquals(Color.BLUE, art.load(cover, 64)!!.asAndroidBitmap().getPixel(10, 10))
        assertArrayEquals(png(Color.BLUE), files.read(cover, step))
        // Asked once since everything was last dropped: showing it again asks nothing more.
        delay(300)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun aCoverNeverKeptThatCannotBeFetchedIsFetchedAgainOnceTheNetworkIsBack() = runBlocking {
        val port = server.port
        server.shutdown()
        val art = artwork()
        assertNull(art.load(cover, 64))
        assertNull(files.read(cover, step))
        art.reconnected()
        assertEquals(1, art.versions.value[cover])

        server = MockWebServer().apply { start(port) }
        server.enqueue(picture(png(Color.GREEN)))
        assertEquals(Color.GREEN, art.load(cover, 64)!!.asAndroidBitmap().getPixel(10, 10))
        assertArrayEquals(png(Color.GREEN), files.read(cover, step))
    }
}
