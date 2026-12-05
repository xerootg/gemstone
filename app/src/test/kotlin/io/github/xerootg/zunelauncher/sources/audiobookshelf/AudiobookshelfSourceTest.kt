package io.github.xerootg.zunelauncher.sources.audiobookshelf

import io.github.xerootg.zunelauncher.media.LateAddress
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.PlayReport
import io.github.xerootg.zunelauncher.media.SourceTrouble
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class AudiobookshelfSourceTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
    private val warnings = ArrayList<String>()
    private val renewed = ArrayList<AbsAuth>()
    private var now = 1_000_000L

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun stop() = server.shutdown()

    private fun source(auth: AbsAuth? = AbsAuth("acc-1", "ref-1", "dev-1"), path: String = "/") = AudiobookshelfSource(
        "abs-1",
        AbsClient(http, server.url(path), auth, renewed::add) { now },
        AbsDevice("1.2.3", "Test Phone"),
        warnings::add,
    ) { now }

    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body).setHeader("Content-Type", "application/json"))

    private fun id(kind: MediaId.Kind, key: String) = MediaId("abs-1", kind, key)

    private fun RecordedRequest.json(): JsonObject = Json.parseToJsonElement(body.readUtf8()).jsonObject

    @Test
    fun booksComeAPageAtATimeWithWhereTheOwnerLeftOff() = runBlocking {
        answer(AbsCanned.authorize)
        answer(AbsCanned.libraries)
        answer(AbsCanned.books("Dune", "The Hobbit", "Emma"))
        val books = source().bookPage(0, 3)
        assertEquals(listOf("Dune", "The Hobbit", "Emma"), books.map { it.title })
        val hobbit = books[1]
        assertEquals("Author 1", hobbit.author)
        assertEquals("Reader 1", hobbit.narrator)
        assertEquals(36_000_500L, hobbit.durationMs)
        assertEquals(9_000_250L, hobbit.resumeMs)
        assertFalse(hobbit.finished)
        // Heard to the end: nothing to resume, and it says so.
        assertEquals(0L, books[2].resumeMs)
        assertTrue(books[2].finished)
        // The server sorts without "the" here, and the list is filed the same way.
        assertEquals("Hobbit, The", hobbit.sortName)
        // No cover on the server, none asked for.
        assertNull(books[0].artwork)
        // Nothing that signs a request is in an item.
        assertEquals(id(MediaId.Kind.Book, "li-b1"), LateAddress.mediaOf(hobbit.uri))
        assertEquals("abs-1", LateAddress.artSourceOf(hobbit.artwork!!))
        assertFalse(hobbit.toString().contains("acc-1"))

        val who = server.takeRequest()
        assertEquals("POST", who.method)
        assertEquals("/api/authorize", who.requestUrl!!.encodedPath)
        assertEquals("Bearer acc-1", who.getHeader("Authorization"))
        assertEquals("/api/libraries", server.takeRequest().requestUrl!!.encodedPath)
        val page = server.takeRequest().requestUrl!!
        assertEquals("/api/libraries/lib-b/items", page.encodedPath)
        assertEquals("100", page.queryParameter("limit"))
        assertEquals("0", page.queryParameter("page"))
        assertEquals("media.metadata.title", page.queryParameter("sort"))
        assertEquals("1", page.queryParameter("minified"))
        // The token travels in the header only, never in the address.
        assertFalse(page.toString().contains("acc-1"))
    }

    @Test
    fun aStretchAcrossTheServersPagesReadsOnToItAndCutsToIt() = runBlocking {
        answer(AbsCanned.authorize)
        answer(AbsCanned.libraries)
        answer(AbsCanned.books(*Array(AudiobookshelfSource.PAGE) { "p$it" }))
        answer(AbsCanned.books(*Array(AudiobookshelfSource.PAGE) { "a$it" }))
        answer(AbsCanned.books("b0", "b1"))
        val source = source()
        val books = source.bookPage(150, 100)
        assertEquals(listOf("a50", "a99", "b0", "b1"), listOf(books[0], books[49], books[50], books[51]).map { it.title })
        assertEquals(52, books.size)
        server.takeRequest()
        server.takeRequest()
        // Books left out of a page can only be known by reading it, so the list is read from
        // the top; what was read is kept, and an earlier page asks nothing more.
        assertEquals("0", server.takeRequest().requestUrl!!.queryParameter("page"))
        assertEquals("1", server.takeRequest().requestUrl!!.queryParameter("page"))
        assertEquals("2", server.takeRequest().requestUrl!!.queryParameter("page"))
        assertEquals("p0", source.bookPage(0, 1).single().title)
        assertEquals(5, server.requestCount)
    }

    @Test
    fun aBookThatIsOnlyAnEbookIsLeftOut() = runBlocking {
        answer(AbsCanned.authorize)
        answer(AbsCanned.libraries)
        answer(AbsCanned.books("Dune", "Emma", "Persuasion", ebooks = setOf("Emma")))
        assertEquals(listOf("Dune", "Persuasion"), source().bookPage(0, 10).map { it.title })
    }

    @Test
    fun pagesForCoverTheStretch() {
        assertEquals(0..0, AudiobookshelfSource.pagesFor(0, 100, 100))
        assertEquals(1..2, AudiobookshelfSource.pagesFor(150, 100, 100))
        assertEquals(2..2, AudiobookshelfSource.pagesFor(200, 1, 100))
    }

    @Test
    fun podcastsListWithTheirEpisodeCounts() = runBlocking {
        answer(AbsCanned.authorize)
        answer(AbsCanned.libraries)
        answer(AbsCanned.podcasts("Night Vale", "Radiolab"))
        val podcasts = source().podcastPage(0, 10)
        assertEquals(listOf("Night Vale", "Radiolab"), podcasts.map { it.title })
        assertEquals("Host 0", podcasts[0].author)
        assertEquals(3, podcasts[0].episodeCount)
        assertEquals(id(MediaId.Kind.Podcast, "li-p0"), podcasts[0].id)
        server.takeRequest()
        server.takeRequest()
        assertEquals("/api/libraries/lib-p/items", server.takeRequest().requestUrl!!.encodedPath)
    }

    @Test
    fun episodesComeNewestFirstWithTheirPlacesAndPlainNotes() = runBlocking {
        answer(AbsCanned.podcast)
        answer(AbsCanned.authorize)
        val episodes = source().episodes(id(MediaId.Kind.Podcast, "li-p0"))
        assertEquals(listOf("3 - Station", "2 - Glow Cloud", "1 - Pilot"), episodes.map { it.title })
        assertEquals(1_500_250L, episodes[0].durationMs)
        assertEquals(600_500L, episodes[1].resumeMs)
        assertTrue(episodes[2].finished)
        // Older answers carry the length only on the file.
        assertEquals(1_200_000L, episodes[2].durationMs)
        assertEquals("Night Vale", episodes[0].show)
        assertEquals("A new dog park & a scientist.\n\nWeather: rain", episodes[2].description)
        assertEquals(id(MediaId.Kind.Episode, "li-p0/ep-2"), episodes[1].id)
        // An episode shows its podcast's cover.
        assertEquals("li-p0", LateAddress.artKeyOf(episodes[0].artwork!!))
        val request = server.takeRequest().requestUrl!!
        assertEquals("/api/items/li-p0", request.encodedPath)
        assertEquals("1", request.queryParameter("expanded"))
    }

    @Test
    fun aBooksChaptersAndItsLatestPlace() = runBlocking {
        answer(AbsCanned.book)
        answer(AbsCanned.authorize)
        val source = source()
        val chapters = source.chapters(id(MediaId.Kind.Book, "li-b1"))
        assertEquals(listOf("An Unexpected Party", "chapter 2"), chapters.map { it.title })
        assertEquals(1_800_500L, chapters[1].startMs)
        assertEquals(36_000_500L, chapters[1].endMs)
        // The full item is kept, so the book's own page asks once.
        val book = source.book(id(MediaId.Kind.Book, "li-b1"))!!
        assertEquals("Andy Serkis", book.narrator)
        assertEquals(9_000_250L, book.resumeMs)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun playingABookOpensASessionWhoseFilesPlayAsOneItem() = runBlocking {
        answer(AbsCanned.bookSession)
        val source = source(path = "/abs/")
        val stream = source.stream(id(MediaId.Kind.Book, "li-b1"))!!
        assertEquals(2, stream.parts.size)
        // The server names files from its root; the path it lives under goes in front.
        assertEquals(server.url("/abs/api/items/li-b1/file/101").toString(), stream.parts[0].uri)
        assertEquals(1_800_500L, stream.parts[0].durationMs)
        assertEquals(34_200_000L, stream.parts[1].durationMs)
        assertEquals(stream.parts[0].uri, stream.uri)
        assertEquals("Bearer acc-1", stream.headers["Authorization"])
        assertFalse(stream.parts.any { it.uri.contains("acc-1") })
        // The player asking again, part by part, uses the same session.
        source.stream(id(MediaId.Kind.Book, "li-b1"))
        assertEquals(1, server.requestCount)

        val play = server.takeRequest()
        assertEquals("/abs/api/items/li-b1/play", play.requestUrl!!.encodedPath)
        val body = play.json()
        assertEquals("true", body["forceDirectPlay"]!!.jsonPrimitive.content)
        assertEquals("dev-1", body["deviceInfo"]!!.jsonObject["deviceId"]!!.jsonPrimitive.content)
        assertEquals("zune-launcher", body["deviceInfo"]!!.jsonObject["clientName"]!!.jsonPrimitive.content)
        assertTrue(body["supportedMimeTypes"]!!.jsonArray.any { it.jsonPrimitive.content == "audio/mpeg" })
    }

    @Test
    fun anEpisodeIsOneFile() = runBlocking {
        answer(AbsCanned.episodeSession)
        val stream = source().stream(id(MediaId.Kind.Episode, "li-p0/ep-2"))!!
        assertTrue(stream.parts.isEmpty())
        assertEquals(server.url("/api/items/li-p0/file/7").toString(), stream.uri)
        assertEquals("/api/items/li-p0/play/ep-2", server.takeRequest().requestUrl!!.encodedPath)
    }

    @Test
    fun aFileOnAnotherServerGetsNoToken() {
        val base = okhttp3.HttpUrl.Builder().scheme("https").host("abs.example.org").build()
        val elsewhere = AudiobookshelfSource.fileUrl(base, "https://cdn.example.net/a.mp3")!!
        assertFalse(AudiobookshelfSource.sameServer(elsewhere, base))
        assertTrue(AudiobookshelfSource.sameServer(AudiobookshelfSource.fileUrl(base, "/api/items/x/file/1")!!, base))
        assertNull(AudiobookshelfSource.fileUrl(base, ""))
    }

    @Test
    fun playingIsReportedToTheSessionAndClosedWhenItStops() = runBlocking {
        answer(AbsCanned.bookSession)
        answer("{}")
        answer("{}")
        val source = source()
        val book = id(MediaId.Kind.Book, "li-b1")
        source.stream(book)
        source.report(book, PlayReport(PlayReport.Stage.Started, 9_000_250, paused = false))
        now += 10_000
        source.report(book, PlayReport(PlayReport.Stage.Progress, 9_010_250, paused = true))
        now += 30_000
        source.report(book, PlayReport(PlayReport.Stage.Stopped, 9_010_250, paused = true))
        server.takeRequest()
        val sync = server.takeRequest()
        assertEquals("/api/session/play-1/sync", sync.requestUrl!!.encodedPath)
        val synced = sync.json()
        assertEquals(9010.25, synced["currentTime"]!!.jsonPrimitive.double, 0.001)
        assertEquals(10.0, synced["timeListened"]!!.jsonPrimitive.double, 0.001)
        assertEquals(36000.5, synced["duration"]!!.jsonPrimitive.double, 0.001)
        val close = server.takeRequest()
        assertEquals("/api/session/play-1/close", close.requestUrl!!.encodedPath)
        // Paused meanwhile: nothing more was heard.
        assertEquals(0.0, close.json()["timeListened"]!!.jsonPrimitive.double, 0.001)
        // A started report needs no call of its own: opening the session started it.
        assertEquals(3, server.requestCount)
    }

    @Test
    fun aSessionTheServerClosedStillKeepsThePlace() = runBlocking {
        answer(AbsCanned.episodeSession)
        answer("Not found", 404)
        answer("{}")
        val source = source()
        val episode = id(MediaId.Kind.Episode, "li-p0/ep-2")
        source.stream(episode)
        source.report(episode, PlayReport(PlayReport.Stage.Started, 0, paused = false))
        source.report(episode, PlayReport(PlayReport.Stage.Progress, 700_000, paused = true))
        server.takeRequest()
        server.takeRequest()
        val kept = server.takeRequest()
        assertEquals("PATCH", kept.method)
        assertEquals("/api/me/progress/li-p0/ep-2", kept.requestUrl!!.encodedPath)
        assertEquals(700.0, kept.json()["currentTime"]!!.jsonPrimitive.double, 0.001)
        // Playing on from what the player already holds, with no session: each place still goes out.
        answer("{}")
        source.report(episode, PlayReport(PlayReport.Stage.Progress, 710_000, paused = false))
        val again = server.takeRequest()
        assertEquals("/api/me/progress/li-p0/ep-2", again.requestUrl!!.encodedPath)
        // Still with the length, so other apps show how far through it is.
        val written = again.json()
        assertEquals(710.0, written["currentTime"]!!.jsonPrimitive.double, 0.001)
        assertEquals(1454.2, written["duration"]!!.jsonPrimitive.double, 0.001)
    }

    @Test
    fun theSessionSaysWhereTheItemWasLeftWithNoCallOfItsOwn() = runBlocking {
        answer(AbsCanned.bookSession)
        val source = source()
        val book = id(MediaId.Kind.Book, "li-b1")
        source.stream(book)
        assertEquals(9_000_250L, source.resumeMs(book))
        assertEquals(1, server.requestCount)
        // A place at the very end is an item heard through, which starts again.
        assertEquals(0L, AudiobookshelfSource.startOf(36_000_000, 36_000_500))
        assertEquals(9_000_250L, AudiobookshelfSource.startOf(9_000_250, 36_000_500))
    }

    @Test
    fun aSessionForAnItemNeverHeardIsNotTrustedForLong() = runBlocking {
        answer(AbsCanned.bookSession)
        answer(AbsCanned.bookSession)
        val source = source()
        val book = id(MediaId.Kind.Book, "li-b1")
        // Loaded ahead and not played: after a minute its place may have moved on elsewhere,
        // so the place is asked for again with a new session.
        source.stream(book)
        now += AudiobookshelfSource.UNHEARD_KEPT_MS
        source.resumeMs(book)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun anotherItemStartingLetsGoOfOnesNeverHeard() = runBlocking {
        answer(AbsCanned.bookSession)
        answer(AbsCanned.episodeSession)
        answer(AbsCanned.bookSession)
        val source = source()
        val book = id(MediaId.Kind.Book, "li-b1")
        val episode = id(MediaId.Kind.Episode, "li-p0/ep-2")
        // The book is tapped and replaced by the episode before it plays.
        source.stream(book)
        source.stream(episode)
        source.report(episode, PlayReport(PlayReport.Stage.Started, 0, paused = false))
        // The episode's own session stays; the book's place is asked for afresh.
        source.resumeMs(episode)
        assertEquals(2, server.requestCount)
        source.resumeMs(book)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun turnedAwayFromOneItemIsNotTheWholeServer() = runBlocking {
        answer("Forbidden", 403)
        val source = source()
        assertEquals(emptyList<Any>(), source.chapters(id(MediaId.Kind.Book, "li-b9")))
        assertNull(source.access.value.trouble)
        // Anywhere else it is the sign-in.
        answer("Forbidden", 403)
        assertEquals(emptyList<Any>(), source.podcastPage(0, 10))
        assertEquals(SourceTrouble.WrongSignIn, source.access.value.trouble)
    }

    @Test
    fun aTurnedDownTokenIsRenewedSealedAgainAndTheCallMadeOnceMore() = runBlocking {
        answer("Unauthorized", 401)
        answer(AbsCanned.login(access = "acc-2", refresh = "ref-2"))
        // "Who am I" is the first call, turned down above and made again after the renewal.
        answer(AbsCanned.authorize)
        answer(AbsCanned.libraries)
        answer(AbsCanned.books("Dune"))
        val source = source()
        assertEquals(listOf("Dune"), source.bookPage(0, 10).map { it.title })
        assertEquals(listOf(AbsAuth("acc-2", "ref-2", "dev-1")), renewed)
        server.takeRequest()
        val refresh = server.takeRequest()
        assertEquals("/auth/refresh", refresh.requestUrl!!.encodedPath)
        assertEquals("ref-1", refresh.getHeader("x-refresh-token"))
        assertNull(refresh.getHeader("Authorization"))
        assertEquals("Bearer acc-2", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun aTokenAboutToRunOutIsRenewedBeforeThePlayerUsesIt() = runBlocking {
        val soon = AbsCanned.jwt(expSeconds = now / 1000 + 30)
        answer(AbsCanned.episodeSession)
        answer(AbsCanned.login(access = "acc-2", refresh = "ref-2"))
        val stream = source(AbsAuth(soon, "ref-1", "dev-1")).stream(id(MediaId.Kind.Episode, "li-p0/ep-2"))!!
        assertEquals("Bearer acc-2", stream.headers["Authorization"])
        assertEquals("acc-2", renewed.single().access)
    }

    @Test
    fun aRefreshTokenTurnedDownMeansSignedOut() = runBlocking {
        answer("Unauthorized", 401)
        answer("""{"error":"Refresh token expired"}""", 401)
        val source = source()
        assertEquals(emptyList<Any>(), source.bookPage(0, 10))
        assertEquals(SourceTrouble.SignedOut, source.access.value.trouble)
        assertTrue(renewed.isEmpty())
    }

    @Test
    fun aWrongKeyIsAWrongSignIn() = runBlocking {
        answer("Unauthorized", 401)
        val source = source(AbsAuth("key-9", null, "dev-1"))
        assertEquals(emptyList<Any>(), source.podcastPage(0, 10))
        assertEquals(SourceTrouble.WrongSignIn, source.access.value.trouble)
        // A key has nothing to renew it with: one call only.
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aServerErrorPutsTheSourceInTroubleAndRecoveryEndsIt() = runBlocking {
        answer("boom", 500)
        val source = source()
        assertEquals(emptyList<Any>(), source.bookPage(0, 10))
        assertEquals(SourceTrouble.Failed, source.access.value.trouble)
        // Failed moments ago: the next list fails at once rather than waiting on the server again.
        assertEquals(emptyList<Any>(), source.podcastPage(0, 10))
        assertEquals(1, server.requestCount)
        source.retry()
        answer(AbsCanned.authorize)
        answer(AbsCanned.libraries)
        answer(AbsCanned.books("Dune"))
        assertEquals(1, source.bookPage(0, 10).size)
        assertNull(source.access.value.trouble)
    }

    @Test
    fun signedOutAsksNothing() = runBlocking {
        val source = source(auth = null)
        assertEquals(SourceTrouble.SignedOut, source.access.value.trouble)
        assertEquals(emptyList<Any>(), source.bookPage(0, 10))
        assertNull(source.stream(id(MediaId.Kind.Book, "li-b1")))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun coversAreAskedAtTheSizeShownWithTheToken() = runBlocking {
        val cover = source().cover(LateAddress.art("abs-1", "li-b1"), 256)!!
        assertTrue(cover.uri.contains("/api/items/li-b1/cover"))
        assertTrue(cover.uri.contains("width=256"))
        assertFalse(cover.uri.contains("acc-1"))
        assertEquals("Bearer acc-1", cover.headers["Authorization"])
        assertNull(source().cover(LateAddress.art("other", "li-b1"), 256))
    }

    @Test
    fun signingOutEndsTheRefreshToken() = runBlocking {
        answer("{}")
        source().signOut()
        val out = server.takeRequest()
        assertEquals("/logout", out.requestUrl!!.encodedPath)
        assertEquals("ref-1", out.getHeader("x-refresh-token"))
    }
}
