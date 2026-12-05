package io.github.xerootg.zunelauncher.sources.fdroid

import io.github.xerootg.zunelauncher.media.InstallStep
import io.github.xerootg.zunelauncher.media.MarketResult
import io.github.xerootg.zunelauncher.media.MarketTrouble
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/** The provider's rules for its copy and its installs, against a server on this machine and a clock of its own. */
class FdroidMarketTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
    private val dir: File = Files.createTempDirectory("fdroid").toFile()
    private val store = CatalogueStore(File(dir, "kept"))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var now = 1_700_000_000_000L

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun stop() {
        scope.cancel()
        server.shutdown()
    }

    private fun market(installer: Installs = Installs { _, _, _, _ -> }) = FdroidMarket(
        store,
        CatalogueFetcher(
            http, File(dir, "cache"), store, IndexParser(FdroidCanned.phone), FdroidCanned.TEST_PIN,
            entryAddress = server.url("/entry.jar").toString(),
            address = { server.url(it).toString() },
        ),
        InstalledApps { null },
        installer,
        scope,
        clock = { now },
    )

    private fun serveEntry(name: String) = server.enqueue(MockResponse().setBody(Buffer().write(FdroidCanned.bytes(name))))

    private fun serveCatalogue() {
        serveEntry("entry-signed.jar")
        server.enqueue(MockResponse().setBody(Buffer().write(FdroidCanned.bytes("index-v2.json"))))
    }

    private suspend fun until(what: () -> Boolean) = withTimeout(5_000) { while (!what()) delay(10) }

    // A first copy, read as opening the apps section does.
    private suspend fun FdroidMarket.firstCopy() {
        serveCatalogue()
        freshen(force = false)
        revision.first { it == 1 }
    }

    @Test
    fun theCopyIsReadAgainOnOpeningOnlyOnceADayOld() = runBlocking {
        val market = market()
        market.firstCopy()
        assertEquals(now, store.checkedAt())
        assertEquals(2, server.requestCount)

        market.freshen(force = false)
        delay(300)
        assertEquals(2, server.requestCount)

        now += 24L * 60 * 60 * 1000
        serveEntry("entry-signed.jar")
        market.freshen(force = false)
        until { store.checkedAt() == now }
        assertEquals(3, server.requestCount)
        // The same catalogue again changes nothing on the pages.
        assertEquals(1, market.revision.value)
    }

    @Test
    fun aPullReadsTheCopyWhateverItsAge() = runBlocking {
        val market = market()
        market.firstCopy()
        now += 1000
        serveEntry("entry-signed.jar")
        market.freshen(force = true)
        until { store.checkedAt() == now }
        assertEquals(3, server.requestCount)
    }

    @Test
    fun aFailedReadKeepsTheCopyAndSaysSoUntilTheCopyIsFoundCurrent() = runBlocking {
        val market = market()
        market.firstCopy()
        serveEntry("entry-other.jar")
        market.freshen(force = true)
        val failed = market.status.first { it?.failed == true }!!
        assertTrue(failed.line, failed.line.contains("the last good one stays"))
        assertTrue(market.app("org.example.notes") is MarketResult.Found)

        // Opening the section again within the day finds the copy current and drops the warning.
        market.freshen(force = false)
        until { market.status.value == null }
    }

    @Test
    fun withNoCopyAShelfWaitsAndThenHearsWhyNoneCame() = runBlocking {
        val market = market()
        server.enqueue(MockResponse().setResponseCode(500))
        assertEquals(MarketResult.Refused(MarketTrouble.Preparing), market.app("org.example.notes"))
        market.status.first { it?.failed == true }
        assertEquals(MarketResult.Refused(MarketTrouble.Failed), market.app("org.example.notes"))
        assertNull(store.load())
    }

    @Test
    fun anInstallThatThrowsEndsAsAFailedLineAndFreesTheButton() = runBlocking {
        val market = market(Installs { _, _, _, _ -> throw IllegalStateException("too many sessions") })
        market.firstCopy()
        assertEquals(MarketResult.Found(Unit), market.install("org.example.notes"))
        val step = market.installing("org.example.notes").first { it is InstallStep.Failed }
        assertTrue(!step.busy)
    }

    @Test
    fun aFinishedInstallsLineIsLetGoWhenItsPageIsLeft() = runBlocking {
        val market = market(Installs { _, _, _, _ -> throw IllegalStateException("too many sessions") })
        market.firstCopy()
        market.install("org.example.notes")
        market.installing("org.example.notes").first { it is InstallStep.Failed }
        market.forget("org.example.notes")
        assertEquals(InstallStep.Idle, market.installing("org.example.notes").value)
    }
}
