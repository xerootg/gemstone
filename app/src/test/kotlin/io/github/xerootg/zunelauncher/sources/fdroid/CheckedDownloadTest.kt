package io.github.xerootg.zunelauncher.sources.fdroid

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/** The gate every app passes before the phone's installer sees it, against a server on this machine. */
class CheckedDownloadTest {
    // SHA-256 of "abc", as published with the algorithm.
    private val abc = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private lateinit var server: MockWebServer
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
    private val apk = File(Files.createTempDirectory("apk").toFile(), "app.apk")

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun stop() = server.shutdown()

    private fun download(body: String, sha256: String = abc, size: Long = 3, code: Int = 200): Boolean {
        server.enqueue(MockResponse().setResponseCode(code).setBody(body))
        return runBlocking { downloadChecked(http, server.url("/app.apk").toString(), apk, sha256, size) }
    }

    @Test
    fun aDownloadMatchingItsHashAndSizeIsKept() {
        assertTrue(download("abc"))
        assertEquals("abc", apk.readText())
    }

    @Test
    fun theHashIsComparedWithoutRegardToCase() {
        assertTrue(download("abc", sha256 = abc.uppercase()))
    }

    @Test
    fun aDownloadWithAnotherHashIsDeleted() {
        assertFalse(download("abd"))
        assertFalse(apk.exists())
    }

    @Test
    fun aDownloadShorterThanPromisedIsDeleted() {
        // Right hash, wrong size: both must hold.
        assertFalse(download("abc", size = 4))
        assertFalse(apk.exists())
    }

    @Test
    fun aDownloadLongerThanPromisedIsCutOffAndDeleted() {
        assertFalse(download("abcd"))
        assertFalse(apk.exists())
    }

    @Test
    fun aServerRefusalThrowsAndLeavesNoFile() {
        assertThrows(IOException::class.java) { download("abc", code = 404) }
        assertFalse(apk.exists())
    }

    @Test
    fun progressCountsTheBytes() {
        server.enqueue(MockResponse().setBody("abc"))
        val seen = ArrayList<Long>()
        runBlocking { downloadChecked(http, server.url("/app.apk").toString(), apk, abc, 3) { seen += it } }
        assertEquals(3L, seen.last())
    }
}
