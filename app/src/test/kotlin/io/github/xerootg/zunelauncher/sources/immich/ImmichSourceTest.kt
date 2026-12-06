package io.github.xerootg.zunelauncher.sources.immich

import io.github.xerootg.zunelauncher.media.LateAddress
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.pictures.PictureList
import io.github.xerootg.zunelauncher.sources.ServerException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

class ImmichSourceTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
    private val asked = CopyOnWriteArrayList<RecordedRequest>()

    // What the mock server answers, by path and the query it is asked with.
    private var answers: (RecordedRequest) -> MockResponse = { MockResponse().setResponseCode(404) }

    @Before
    fun start() {
        server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    asked += request
                    return answers(request)
                }
            }
            start()
        }
    }

    @After
    fun stop() = server.shutdown()

    private fun json(body: String, code: Int = 200) = MockResponse().setResponseCode(code).setBody(body).setHeader("Content-Type", "application/json")

    private fun source(key: String? = KEY) = ImmichSource("immich-1", key?.let { ImmichClient(http, server.url("/"), it) })

    @Test
    fun albumsAreListedByNameWithTheirCoverAndCount() = runBlocking {
        answers = {
            json("""[
                {"id":"$A2","albumName":"zoo","albumThumbnailAssetId":"$P1","assetCount":12,"shared":false},
                {"id":"$A1","albumName":"Beach ","albumThumbnailAssetId":null,"assetCount":0}
            ]""")
        }
        val albums = source().albums()
        assertEquals(listOf("Beach", "zoo"), albums.map { it.name })
        assertEquals(listOf(0, 12), albums.map { it.count })
        assertEquals(A2, albums[1].albumId)
        assertNull(albums[0].cover)
        // The cover is a late address naming only the source and the picture.
        val cover = albums[1].cover!!
        assertEquals("immich-1", LateAddress.artSourceOf(cover))
        assertFalse(cover.contains(KEY))
        assertEquals("/api/albums", asked.single().requestUrl!!.encodedPath)
        assertEquals(KEY, asked.single().getHeader("x-api-key"))
    }

    @Test
    fun theTimelineIsItsMonthsNewestFirstLeavingOutEmptyOnes() = runBlocking {
        answers = { json("""[{"timeBucket":"2024-01-01","count":3},{"timeBucket":"2025-12-01","count":40},{"timeBucket":"2023-06-01","count":0}]""") }
        val months = source().months()
        assertEquals(listOf("december 2025", "january 2024"), months.map { it.name })
        assertEquals(listOf(40, 3), months.map { it.count })
        assertEquals("2025-12-01", months[0].month)
        val call = asked.single().requestUrl!!
        assertEquals("/api/timeline/buckets", call.encodedPath)
        // The library's timeline leaves out what is archived or hidden, as Immich's own does.
        assertEquals("timeline", call.queryParameter("visibility"))
        assertNull(call.queryParameter("albumId"))
    }

    @Test
    fun aMonthsPicturesComeFromItsBucketWithVideosAndTheirLengthsInEitherForm() = runBlocking {
        answers = {
            json("""{"id":["$P1","$P2","$P3","not-an-id"],"isImage":[true,false,false,true],"ratio":[1.5,0.5625,null,1],
                "duration":[null,15000,"0:01:02.500000",null]}""")
        }
        val month = PictureFolder(PictureFolder.MONTH + "2025-12-01", "december 2025", 3, null)
        val pictures = source().pictures(month, "2025-12-01")
        // Anything that is not an asset id never becomes part of an address.
        assertEquals(listOf(P1, P2, P3), pictures.map { it.id })
        assertEquals(listOf(false, true, true), pictures.map { it.video })
        assertEquals(listOf(0L, 15_000L, 62_500L), pictures.map { it.durationMs })
        assertEquals(listOf(1.5f, 0.5625f, 1f), pictures.map { it.ratio })
        assertEquals("2025-12-01", asked.single().requestUrl!!.queryParameter("timeBucket"))
    }

    @Test
    fun anAlbumIsReadMonthByMonthAPageAtATime() = runBlocking {
        // Three months of 100 pictures each: a page is enough months for at least PAGE pictures.
        val months = listOf("2025-03-01", "2025-02-01", "2025-01-01")
        answers = { request ->
            val url = request.requestUrl!!
            when {
                // Every call about the album names it.
                url.queryParameter("albumId") != A1 -> MockResponse().setResponseCode(400)
                else -> when (url.encodedPath) {
                    "/api/timeline/buckets" -> json(months.joinToString(",", "[", "]") { """{"timeBucket":"$it","count":100}""" })
                    "/api/timeline/bucket" -> {
                        val m = months.indexOf(url.queryParameter("timeBucket"))
                        json(bucket((0 until 100).map { uuid(m * 100 + it) }))
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val album = PictureFolder(PictureFolder.ALBUM + A1, "trip", 300, null)
        val source = source()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val list = PictureList(scope, { source.monthsOf(album) }, { source.pictures(album, it) })
            list.more()
            // The first page stops after the month that brings it to PAGE or more.
            waitFor { list.items?.size == 200 }
            assertFalse(list.done)
            // Only the months that page needed were read.
            assertEquals(2, asked.count { it.requestUrl!!.encodedPath == "/api/timeline/bucket" })
            // Asked again until the read under way has ended and the next has read the rest.
            waitFor {
                list.more()
                list.done
            }
            assertEquals(300, list.items!!.size)
            assertEquals((0 until 300).map(::uuid), list.items!!.map { it.id })
            // The months list was asked for once, and no month twice.
            assertEquals(1, asked.count { it.requestUrl!!.encodedPath == "/api/timeline/buckets" })
            assertEquals(3, asked.count { it.requestUrl!!.encodedPath == "/api/timeline/bucket" })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun thumbnailPreviewAndVideoAddressesCarryNoKeyWhereTheyAreKept() = runBlocking {
        val source = source()
        val picture = Picture(P1, video = true, ratio = 1f, durationMs = 5000, artwork = LateAddress.art("immich-1", "asset/$P1"))
        // What a queued item and the media session hold: the late addresses only.
        val video = source.video(picture, "december 2025")
        assertTrue(LateAddress.isLate(video.uri))
        assertFalse(video.uri.contains(KEY))
        assertFalse(video.artwork!!.contains(KEY))
        assertFalse(video.toString().contains(KEY))

        // The real addresses, made only as something loads, keep the key in a header, never in the address.
        val small = source.cover(picture.artwork, 128)!!
        assertTrue(small.uri.endsWith("/api/assets/$P1/thumbnail?size=thumbnail"))
        assertFalse(small.uri.contains(KEY))
        assertEquals(KEY, small.headers["x-api-key"])
        val large = source.cover(picture.artwork, 1024)!!
        assertTrue(large.uri.endsWith("/api/assets/$P1/thumbnail?size=preview"))
        val full = source.fullSize(P1)!!
        assertTrue(full.uri.endsWith("/api/assets/$P1/thumbnail?size=fullsize"))
        assertFalse(full.uri.contains(KEY))
        val stream = source.stream(MediaId("immich-1", MediaId.Kind.Video, P1))!!
        assertTrue(stream.uri.endsWith("/api/assets/$P1/video/playback"))
        assertFalse(stream.uri.contains(KEY))

        // Another source's artwork, or a key that is not an asset id, is never turned into an address.
        assertNull(source.cover(LateAddress.art("other", "asset/$P1"), 128))
        assertNull(source.cover(LateAddress.art("immich-1", "asset/../../users/me"), 128))
        assertNull(source.stream(MediaId("immich-1", MediaId.Kind.Video, "../users/me")))
        // Signed out, nothing is made at all.
        assertNull(source(key = null).cover(picture.artwork, 128))
    }

    @Test
    fun aCommonPictureIsSharedAsUploadedAndARawOneAsTheFullSizeCopy() = runBlocking {
        assertTrue(ImmichSource.sharesAsUploaded("image/jpeg"))
        assertTrue(ImmichSource.sharesAsUploaded("IMAGE/HEIC"))
        assertFalse(ImmichSource.sharesAsUploaded("image/x-nikon-nef"))
        assertFalse(ImmichSource.sharesAsUploaded("image/dng"))
        assertFalse(ImmichSource.sharesAsUploaded(null))

        answers = { MockResponse().setBody("bytes").setHeader("Content-Type", "image/jpeg") }
        val source = source()
        assertEquals("bytes", source.shareFile(P1, asUploaded = true) { it.body!!.string() })
        assertEquals("bytes", source.shareFile(P1, asUploaded = false) { it.body!!.string() })
        assertEquals("/api/assets/$P1/original", asked[0].requestUrl!!.encodedPath)
        assertEquals("/api/assets/$P1/thumbnail?size=fullsize", asked[1].path)
        // A file is asked for with the key in its header, and not as JSON.
        assertEquals(KEY, asked[1].getHeader("x-api-key"))
        assertNull(asked[1].getHeader("Accept"))
    }

    @Test
    fun aSlowFileOutlastsTheWholeCallLimitThatHoldsTheApiCalls() = runBlocking {
        // A body that keeps coming, slowly, for longer than the whole-call limit of the client.
        val short = OkHttpClient.Builder().callTimeout(1, TimeUnit.SECONDS).build()
        val client = ImmichClient(short, server.url("/"), KEY)
        val body = "x".repeat(40)
        answers = { MockResponse().setBody(body).throttleBody(10, 500, TimeUnit.MILLISECONDS) }

        assertEquals(body, client.open(client.url("assets/$P1/original")) { it.body!!.string() })
        try {
            client.get("users/me", emptyList(), ImmichUser.serializer())
            fail("an API call is held to the whole-call limit")
        } catch (e: ImmichException) {
            assertEquals(SourceTrouble.Unreachable, e.trouble)
        }
    }

    @Test
    fun aRefusedKeyPutsTheSourceInTroubleAndSaysWhy() = runBlocking {
        answers = { json("""{"message":"Invalid API key"}""", code = 401) }
        val source = source()
        try {
            source.albums()
            fail("a refused key should fail")
        } catch (e: ServerException) {
            assertEquals(SourceTrouble.WrongSignIn, e.trouble)
            assertFalse(e.message.orEmpty().contains(KEY))
        }
        assertEquals(SourceTrouble.WrongSignIn, source.access.value.trouble)
    }

    @Test
    fun anUnreachableServerSaysSoAndTheListKeepsWhatItHad() = runBlocking {
        val source = source()
        server.shutdown()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val list = PictureList(scope, { source.months().map { it.month!! } }, { emptyList() })
            list.more()
            waitFor { list.trouble != null }
            assertEquals(SourceTrouble.Unreachable, list.trouble)
            assertNull(list.items)
            assertEquals(SourceTrouble.Unreachable, source.access.value.trouble)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun monthNamesReadPlainly() {
        assertEquals("march 2021", ImmichSource.monthName("2021-03-01"))
        assertEquals("march 2021", ImmichSource.monthName("2021-03-01T00:00:00.000Z"))
        assertEquals("someday", ImmichSource.monthName("someday"))
    }

    private suspend fun waitFor(condition: () -> Boolean) = withTimeout(5000) {
        while (!condition()) delay(10)
    }

    private fun bucket(ids: List<String>) =
        """{"id":${ids.joinToString(",", "[", "]") { "\"$it\"" }},"isImage":${ids.joinToString(",", "[", "]") { "true" }},"ratio":${ids.joinToString(",", "[", "]") { "1.0" }}}"""

    private companion object {
        const val KEY = "secret-key-123"
        const val A1 = "11111111-1111-4111-8111-111111111111"
        const val A2 = "22222222-2222-4222-8222-222222222222"
        const val P1 = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
        const val P2 = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
        const val P3 = "cccccccc-cccc-4ccc-8ccc-cccccccccccc"

        fun uuid(n: Int) = "00000000-0000-4000-8000-%012d".format(n)
    }
}
