package io.github.xerootg.zunelauncher.sources.ytmusic

import io.github.xerootg.zunelauncher.media.CombinedSource
import io.github.xerootg.zunelauncher.media.LabelledSource
import io.github.xerootg.zunelauncher.media.LateAddress
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.PageAsk
import io.github.xerootg.zunelauncher.sources.CatalogueSwitch
import io.github.xerootg.zunelauncher.sources.SwitchedCatalogue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale
import java.util.concurrent.TimeUnit

/** With the catalogue switched off it does not exist, and nothing ever reaches the service. */
class YtMusicOffTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var made = 0

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
        // Whatever is asked answers, so a request that got out would be counted, not hang.
        repeat(8) { server.enqueue(MockResponse().setBody(YtCanned.newReleases)) }
    }

    @After
    fun stop() {
        scope.cancel()
        server.shutdown()
    }

    // Everything the catalogue would reach goes to the mock server: its catalogue calls and, in
    // place of the extractor, a stream lookup made through the same client.
    private fun catalogue(): SwitchedCatalogue {
        made++
        val streams = AudioStreams { videoId ->
            http.newCall(okhttp3.Request.Builder().url(server.url("/stream/$videoId")).build()).execute().close()
            emptyList()
        }
        return SwitchedCatalogue(YtMusicSource(streams), YtMusicMarket.NAME, YtMusicMarket(YtMusicClient(http, server.url("/youtubei/v1/"), Locale.UK)))
    }

    @Test
    fun switchedOffNothingIsMadeAndTheServiceHearsNothing() = runBlocking {
        val on = MutableStateFlow(false)
        val switch = CatalogueSwitch(on, scope, ::catalogue)
        val entries = MutableStateFlow(switch.catalogues.value.map { LabelledSource(it.source, it.label) })
        val library = CombinedSource(entries)
        assertTrue(switch.catalogues.value.isEmpty())
        // A song and a cover left in the queue from when it was on find no source to ask.
        val song = MediaId(YtMusicSource.NAME, MediaId.Kind.Track, "v-1")
        assertNull(library.stream(song))
        assertNull(library.cover(LateAddress.art(YtMusicSource.NAME, "https://lh3.googleusercontent.com/x=w60-h60"), 256))
        assertEquals(false, library.passesOver(song))
        assertEquals(false, library.forgetStream(song))
        delay(100)
        assertEquals(0, made)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun switchedOnItAsksAndSwitchedOffAgainItIsGone() = runBlocking {
        val on = MutableStateFlow(false)
        val switch = CatalogueSwitch(on, scope, ::catalogue)
        on.value = true
        withTimeout(2_000) { while (switch.catalogues.value.isEmpty()) delay(10) }
        // Being made asks nothing; only a page asking does.
        assertEquals(0, server.requestCount)
        switch.catalogues.value.single().provider.music!!.newReleases(PageAsk())
        assertEquals(1, server.requestCount)
        on.value = false
        withTimeout(2_000) { while (switch.catalogues.value.isNotEmpty()) delay(10) }
        assertEquals(1, made)
        assertEquals(1, server.requestCount)
    }
}
