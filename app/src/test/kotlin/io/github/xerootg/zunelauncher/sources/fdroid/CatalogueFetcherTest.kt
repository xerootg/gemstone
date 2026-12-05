package io.github.xerootg.zunelauncher.sources.fdroid

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/** The whole read, against a server on this machine serving the canned files; nothing goes to the network. */
class CatalogueFetcherTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
    private val dir: File = Files.createTempDirectory("fdroid").toFile()
    private val store = CatalogueStore(File(dir, "kept"))

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun stop() = server.shutdown()

    private fun fetcher() = CatalogueFetcher(
        http, File(dir, "cache"), store, IndexParser(FdroidCanned.phone), FdroidCanned.TEST_PIN,
        entryAddress = server.url("/entry.jar").toString(),
        address = { server.url(it).toString() },
    )

    private fun serve(entry: String, index: ByteArray = FdroidCanned.bytes("index-v2.json")) {
        server.enqueue(MockResponse().setBody(Buffer().write(FdroidCanned.bytes(entry))))
        server.enqueue(MockResponse().setBody(Buffer().write(index)))
    }

    @Test
    fun aVerifiedCatalogueBecomesTheKeptCopy() = runBlocking {
        serve("entry-signed.jar")
        val steps = ArrayList<FetchStep>()
        assertTrue(fetcher().fetch(null) { steps += it })
        val kept = store.load()!!
        assertEquals(FdroidCanned.ENTRY_TIME, kept.head.timestamp)
        assertEquals(3, kept.entries.size)
        assertEquals(FetchStep.Entry, steps.first())
        assertEquals(FetchStep.Sorting, steps.last())
        assertEquals("/entry.jar", server.takeRequest().path)
        assertEquals("/index-v2.json", server.takeRequest().path)
        // The downloads are gone once read.
        assertEquals(emptyList<String>(), File(dir, "cache").list()!!.toList())
    }

    @Test
    fun theSameCatalogueAgainIsNotDownloaded() = runBlocking {
        server.enqueue(MockResponse().setBody(Buffer().write(FdroidCanned.bytes("entry-signed.jar"))))
        assertFalse(fetcher().fetch(CatalogueHead(FdroidCanned.ENTRY_TIME, madeFor = FdroidCanned.phone.key)) {})
        assertEquals(1, server.requestCount)
    }

    @Test
    fun theSameCatalogueIsSortedAgainForAPhoneThatChanged() = runBlocking {
        serve("entry-signed.jar")
        assertTrue(fetcher().fetch(CatalogueHead(FdroidCanned.ENTRY_TIME, madeFor = FdroidCanned.phone.copy(sdk = 34).key)) {})
        assertEquals(FdroidCanned.phone.key, store.load()!!.head.madeFor)
    }

    @Test
    fun anOlderCatalogueIsRefused() {
        server.enqueue(MockResponse().setBody(Buffer().write(FdroidCanned.bytes("entry-signed.jar"))))
        assertThrows(CatalogueRefused::class.java) { runBlocking { fetcher().fetch(CatalogueHead(FdroidCanned.ENTRY_TIME + 1, madeFor = FdroidCanned.phone.key)) {} } }
    }

    @Test
    fun aFailedSignatureLeavesTheKeptCopy() = runBlocking {
        serve("entry-signed.jar")
        fetcher().fetch(null) {}
        serve("entry-other.jar")
        assertThrows(CatalogueRefused::class.java) { runBlocking { fetcher().fetch(CatalogueHead(0)) {} } }
        assertEquals(3, store.load()!!.entries.size)
    }

    @Test
    fun anIndexThatDoesNotMatchItsEntryIsNeverRead() {
        val altered = FdroidCanned.text("index-v2.json").replace("Calculator", "Kalkulator").toByteArray()
        serve("entry-signed.jar", altered)
        assertThrows(CatalogueRefused::class.java) { runBlocking { fetcher().fetch(null) {} } }
        assertEquals(null, store.load())
    }

    @Test
    fun anIndexLongerThanItsEntrySaysIsCutOff() {
        serve("entry-signed.jar", FdroidCanned.bytes("index-v2.json") + " ".toByteArray())
        assertThrows(TooLong::class.java) { runBlocking { fetcher().fetch(null) {} } }
        assertEquals(null, store.load())
    }
}
