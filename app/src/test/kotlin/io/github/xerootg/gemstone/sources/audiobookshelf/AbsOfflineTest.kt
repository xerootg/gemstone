package io.github.xerootg.gemstone.sources.audiobookshelf

import io.github.xerootg.gemstone.backup.MapBlobs
import io.github.xerootg.gemstone.data.HashedFiles
import io.github.xerootg.gemstone.media.MediaId
import io.github.xerootg.gemstone.media.PlayReport
import io.github.xerootg.gemstone.media.SourceTrouble
import io.github.xerootg.gemstone.net.FakeNetwork
import io.github.xerootg.gemstone.net.Reach
import io.github.xerootg.gemstone.net.WaitingWrites
import io.github.xerootg.gemstone.net.gatedClient
import io.github.xerootg.gemstone.sources.KeptAnswers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/** Where books and episodes were left, and their lists, while the server cannot be reached. */
class AbsOfflineTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private val network = FakeNetwork()
    private val blobs = MapBlobs()
    private val places = WaitingWrites(blobs, "places.json", WaitingPlace.serializer())
    private var now = 1_000_000L

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun stop() = server.shutdown()

    private fun source(kept: KeptAnswers? = null, address: HttpUrl = server.url("/")) = AudiobookshelfSource(
        "abs-1",
        AbsClient(gatedClient(network), address, AbsAuth("acc-1", "ref-1", "dev-1"), {}, kept) { now },
        AbsDevice("1.2.3", "Test Phone"),
        {},
        places,
    ) { now }

    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body).setHeader("Content-Type", "application/json"))

    private val episode = MediaId("abs-1", MediaId.Kind.Episode, "li-p0/ep-2")

    @Test
    fun aPlaceLeftOfflineWaitsAndIsWrittenOnceWhenBack() = runBlocking {
        val source = source()
        network.reach.value = Reach.None
        source.report(episode, PlayReport(PlayReport.Stage.Progress, 700_000, paused = true))
        assertEquals(0, server.requestCount)
        assertEquals(700_000L, places.all().values.single().positionMs)

        network.reach.value = Reach.Internet
        // The server has no place of its own for it yet.
        answer("Not found", 404)
        answer("{}")
        source.sendPlaces()?.join()
        assertEquals("GET", server.takeRequest(1, TimeUnit.SECONDS)!!.method)
        val written = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("PATCH", written.method)
        assertEquals("/api/me/progress/li-p0/ep-2", written.requestUrl!!.encodedPath)
        assertEquals(700.0, Json.parseToJsonElement(written.body.readUtf8()).jsonObject["currentTime"]!!.jsonPrimitive.double, 0.001)
        assertTrue(places.all().isEmpty())
        source.sendPlaces()?.join()
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun aPlaceTheServerMissedWhileThePhoneStayedOnlineIsWrittenOnceItAnswersAgain() = runBlocking {
        val address = server.url("/")
        // The server restarting: nothing listens on its port, while the phone's network is fine.
        server.shutdown()
        val source = source(address = address)
        source.report(episode, PlayReport(PlayReport.Stage.Progress, 700_000, paused = true))
        assertEquals(700_000L, places.all().values.single().positionMs)

        server = MockWebServer().apply { start(address.port) }
        answer("Not found", 404)
        answer("{}")
        // As the app offers what waited now and then while the phone stays online.
        source.sendWaiting()
        assertEquals("GET", server.takeRequest(1, TimeUnit.SECONDS)!!.method)
        assertEquals("PATCH", server.takeRequest(1, TimeUnit.SECONDS)!!.method)
        source.sendPlaces()?.join()
        assertTrue(places.all().isEmpty())
        source.sendWaiting()
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun aLaterPlaceTheServerHeardElsewhereIsNotWrittenOver() = runBlocking {
        val source = source()
        network.reach.value = Reach.None
        source.report(episode, PlayReport(PlayReport.Stage.Progress, 700_000, paused = true))
        network.reach.value = Reach.Internet
        answer("""{"lastUpdate":${now + 60_000},"currentTime":900}""")
        source.sendPlaces()?.join()
        assertEquals("GET", server.takeRequest(1, TimeUnit.SECONDS)!!.method)
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
        assertTrue(places.all().isEmpty())
    }

    @Test
    fun theBooksAreListedFromWhatWasKeptWithTheirPlacesButNoTokenIsKept() = runBlocking {
        val kept = KeptAnswers(HashedFiles(folder.newFolder("answers"), KeptAnswers.LIMIT_BYTES)) { now }
        val withTokens = AbsCanned.authorize.replace(""""username":"owner",""", """"username":"owner","token":"secret-token","accessToken":"secret-access",""")
        answer(withTokens)
        answer(AbsCanned.libraries)
        answer(AbsCanned.books("Dune", "The Hobbit"))
        assertEquals(2, source(kept).bookPage(0, 2).size)
        for (file in folder.root.walkTopDown().filter { it.isFile }) {
            assertFalse(file.readText().contains("secret"))
        }

        network.reach.value = Reach.None
        val offline = source(kept)
        val books = offline.bookPage(0, 2)
        assertEquals(listOf("Dune", "The Hobbit"), books.map { it.title })
        // Shown at once from what was kept; the server is asked afterwards, and that says offline.
        assertEquals(SourceTrouble.Offline, withTimeout(5_000) { offline.access.first { it.trouble != null } }.trouble)
        assertEquals(3, server.requestCount)
    }

    // The server's answer about a place, its clock reading [serverNow] as it answers.
    private fun heard(lastUpdate: Long, serverNow: Long) = server.enqueue(
        MockResponse().setBody("""{"lastUpdate":$lastUpdate,"currentTime":900}""").setHeader("Content-Type", "application/json")
            .setHeader("Date", DateTimeFormatter.RFC_1123_DATE_TIME.format(Instant.ofEpochMilli(serverNow).atOffset(ZoneOffset.UTC))),
    )

    @Test
    fun aServerClockBehindThePhonesStillKeepsALaterPlaceHeardElsewhere() = runBlocking {
        now = 1_800_000_000_000L
        val source = source()
        network.reach.value = Reach.None
        source.report(episode, PlayReport(PlayReport.Stage.Progress, 700_000, paused = true))
        val left = now
        now += 60_000
        network.reach.value = Reach.Internet
        // The server's clock is an hour behind; another device told it a place half a minute after this one was left.
        heard(lastUpdate = left - 3_600_000 + 30_000, serverNow = now - 3_600_000)
        source.sendPlaces()?.join()
        assertEquals("GET", server.takeRequest(1, TimeUnit.SECONDS)!!.method)
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
        assertTrue(places.all().isEmpty())
    }

    @Test
    fun aServerClockAheadOfThePhonesDoesNotLetAnOlderPlaceWin() = runBlocking {
        now = 1_800_000_000_000L
        val source = source()
        network.reach.value = Reach.None
        source.report(episode, PlayReport(PlayReport.Stage.Progress, 700_000, paused = true))
        val left = now
        now += 60_000
        network.reach.value = Reach.Internet
        // The server's clock is an hour ahead; the place it holds was told half a minute before this one was left.
        heard(lastUpdate = left + 3_600_000 - 30_000, serverNow = now + 3_600_000)
        answer("{}")
        source.sendPlaces()?.join()
        assertEquals("GET", server.takeRequest(1, TimeUnit.SECONDS)!!.method)
        assertEquals("PATCH", server.takeRequest(1, TimeUnit.SECONDS)!!.method)
        assertTrue(places.all().isEmpty())
    }
}
