package io.github.xerootg.zunelauncher.sources.jellyfin

import io.github.xerootg.zunelauncher.media.LateAddress
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.PlayReport
import io.github.xerootg.zunelauncher.media.Shelf
import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.sources.ServerCalls
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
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

class JellyfinSourceTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
    private val info = JellyfinClientInfo("1.2.3", "Test Phone")
    private val auth = JellyfinAuth("u-1", "tok-123", "dev-1")
    private val warnings = ArrayList<String>()
    private var now = 1_000_000L

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun stop() = server.shutdown()

    private fun source(signedIn: Boolean = true) = JellyfinSource(
        "jellyfin-1",
        JellyfinClient(http, server.url("/"), info, "dev-1", auth.takeIf { signedIn }),
        { PhoneCodecs(mapOf("h264" to VideoLimit(1920, 1080, tenBit = false), "hevc" to VideoLimit(3840, 2160, tenBit = true)), setOf("aac", "opus")) },
        warnings::add,
    ) { now }

    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body).setHeader("Content-Type", "application/json"))

    private fun id(kind: MediaId.Kind, key: String) = MediaId("jellyfin-1", kind, key)

    private fun RecordedRequest.json() = Json.parseToJsonElement(body.readUtf8()).jsonObject

    @Test
    fun filmsComeAPageAtATimeWithResumePoints() = runBlocking {
        answer(JellyfinCanned.films("Alien", "Brazil", "Heat"))
        val films = source().videoPage(Shelf.Films, 20, 3)
        assertEquals(listOf("Alien", "Brazil", "Heat"), films.map { it.title })
        assertEquals(Shelf.Films, films[0].shelf)
        assertEquals("1990", films[0].line)
        assertEquals(6_723_000L, films[0].durationMs)
        // Left partway, watched to the end, never started.
        assertEquals(0L, films[0].resumeMs)
        assertEquals(2_520_000L, films[1].resumeMs)
        assertEquals(0L, films[2].resumeMs)
        // Nothing that signs a request is in an item.
        assertEquals(id(MediaId.Kind.Video, "m-0"), LateAddress.mediaOf(films[0].uri))
        assertEquals("jellyfin-1", LateAddress.artSourceOf(films[0].artwork!!))
        assertFalse(films[0].artwork!!.contains("tok-123"))

        val request = server.takeRequest()
        val url = request.requestUrl!!
        assertEquals("/Items", url.encodedPath)
        assertEquals("u-1", url.queryParameter("userId"))
        assertEquals("Movie", url.queryParameter("IncludeItemTypes"))
        assertEquals("SortName", url.queryParameter("SortBy"))
        assertEquals("20", url.queryParameter("StartIndex"))
        assertEquals("3", url.queryParameter("Limit"))
        assertTrue(request.getHeader("Authorization")!!.contains("Token=\"tok-123\""))
        // The token travels in the header only, never in the address.
        assertFalse(url.toString().contains("tok-123"))
    }

    @Test
    fun aFilmIsReadAgainOnItsOwnWithWhereItWasLeft() = runBlocking {
        answer(JellyfinCanned.films("Alien", "Brazil"))
        // The canned second film was left partway; ask for it alone.
        val film = source().video(id(MediaId.Kind.Video, "m-1"))
        assertEquals("Brazil", film?.title)
        assertEquals(2_520_000L, film?.resumeMs)
        val url = server.takeRequest().requestUrl!!
        assertEquals("/Items", url.encodedPath)
        assertEquals("m-1", url.queryParameter("Ids"))
        assertEquals("u-1", url.queryParameter("userId"))
    }

    @Test
    fun onlyFilmsAreReadAlone() = runBlocking {
        answer("""{"Items":[{"Name":"Pilot","Id":"e-1","Type":"Episode"}]}""")
        val source = source()
        assertNull(source.video(id(MediaId.Kind.Video, "e-1")))
        assertNull(source.video(id(MediaId.Kind.Season, "sh-0/s-0")))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun filmsAndShowsKeepTheNameTheServerSortedBy() = runBlocking {
        answer(JellyfinCanned.films("The Abyss", "Brazil"))
        answer(JellyfinCanned.shows("The Wire"))
        val source = source()
        val films = source.videoPage(Shelf.Films, 0, 2)
        assertEquals("The Abyss", films[0].title)
        assertEquals("abyss", films[0].sortName)
        assertEquals("SortName,ChildCount,Overview", server.takeRequest().requestUrl!!.queryParameter("Fields"))
        val show = source.showPage(0, 1).single()
        assertEquals("The Wire", show.title)
        assertEquals("wire", show.sortName)
    }

    @Test
    fun aMissingSortNameFallsBackToTheTitle() = runBlocking {
        answer("""{"Items":[{"Name":"Heat","Id":"m-9","Type":"Movie"}]}""")
        assertEquals("Heat", source().videoPage(Shelf.Films, 0, 1).single().sortName)
    }

    @Test
    fun aLongPageIsSeveralCallsAndAShortOneIsTheEnd() = runBlocking {
        answer(JellyfinCanned.films(*Array(JellyfinSource.MAX_PAGE) { "x$it" }))
        answer(JellyfinCanned.films("last"))
        val films = source().videoPage(Shelf.Films, 0, JellyfinSource.MAX_PAGE + 10)
        assertEquals(JellyfinSource.MAX_PAGE + 1, films.size)
        assertEquals("${JellyfinSource.MAX_PAGE}", server.takeRequest().requestUrl!!.queryParameter("Limit"))
        assertEquals("${JellyfinSource.MAX_PAGE}", server.takeRequest().requestUrl!!.queryParameter("StartIndex"))
    }

    @Test
    fun clipsAndMusicAreNotAskedFor() = runBlocking {
        val source = source()
        assertEquals(emptyList<Any>(), source.videoPage(Shelf.Clips, 0, 10))
        assertEquals(emptyList<Any>(), source.trackPage(0, 10))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun showsOpenToSeasonsAndEpisodes() = runBlocking {
        answer(JellyfinCanned.shows("Breaking Bad"))
        answer(JellyfinCanned.seasons)
        answer(JellyfinCanned.episodes)
        val source = source()
        val show = source.showPage(0, 50).single()
        assertEquals(id(MediaId.Kind.Show, "sh-0"), show.id)
        assertEquals("Series", server.takeRequest().requestUrl!!.queryParameter("IncludeItemTypes"))

        val seasons = source.seasons(show.id)
        assertEquals(listOf("Season 1", "Season 2"), seasons.map { it.title })
        assertEquals("7 episodes", seasons[0].line)
        assertEquals("1 episode", seasons[1].line)
        // A season without its own picture shows the show's.
        assertEquals("sh-0/p0", LateAddress.artKeyOf(seasons[1].artwork!!))
        assertEquals("/Shows/sh-0/Seasons", server.takeRequest().requestUrl!!.encodedPath)

        val episodes = source.videos(seasons[0].id)
        assertEquals(listOf("Pilot", "Cat's in the Bag..."), episodes.map { it.title })
        assertEquals("Breaking Bad", episodes[0].subtitle)
        assertEquals("episode 2", episodes[1].line)
        assertEquals(600_000L, episodes[1].resumeMs)
        assertEquals("sh-0/p0", LateAddress.artKeyOf(episodes[1].artwork!!))
        val url = server.takeRequest().requestUrl!!
        assertEquals("/Shows/sh-0/Episodes", url.encodedPath)
        assertEquals("se-1", url.queryParameter("seasonId"))
    }

    @Test
    fun aDeadServerPutsTheSourceInTroubleUntilItAnswers() = runBlocking {
        answer("oops", code = 500)
        val source = source()
        assertEquals(emptyList<Any>(), source.showPage(0, 10))
        assertEquals(SourceTrouble.Failed, source.access.value.trouble)
        // Left alone for a while: no second call.
        assertEquals(emptyList<Any>(), source.showPage(0, 10))
        assertEquals(1, server.requestCount)
        now += ServerCalls.FAIL_FAST_MS + 1
        answer(JellyfinCanned.shows("Lost"))
        assertEquals(listOf("Lost"), source.showPage(0, 10).map { it.title })
        assertNull(source.access.value.trouble)
    }

    @Test
    fun aRevokedTokenIsAWrongSignIn() = runBlocking {
        answer("", code = 401)
        val source = source()
        assertEquals(emptyList<Any>(), source.videoPage(Shelf.Films, 0, 10))
        assertEquals(SourceTrouble.WrongSignIn, source.access.value.trouble)
    }

    @Test
    fun aMissingSeasonEmptiesOnlyThatAnswer() = runBlocking {
        answer("", code = 404)
        val source = source()
        assertEquals(emptyList<Any>(), source.videos(id(MediaId.Kind.Season, "sh-0/gone")))
        assertNull(source.access.value.trouble)
    }

    @Test
    fun signedOutAsksNothing() = runBlocking {
        val source = source(signedIn = false)
        assertEquals(SourceTrouble.SignedOut, source.access.value.trouble)
        assertEquals(emptyList<Any>(), source.videoPage(Shelf.Films, 0, 10))
        assertNull(source.stream(id(MediaId.Kind.Video, "m-0")))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun aPlayableFileIsPlayedDirectlyAndKeptForTheWholePlay() = runBlocking {
        answer(JellyfinCanned.directPlay)
        val source = source()
        val stream = source.stream(id(MediaId.Kind.Video, "m-0"))!!
        assertNull(stream.type)
        assertTrue(stream.uri.contains("/Videos/m-0/stream"))
        assertTrue(stream.uri.contains("static=true"))
        assertTrue(stream.uri.contains("playSessionId=ps-1"))
        assertFalse(stream.uri.contains("tok-123"))
        assertTrue(stream.headers.getValue("Authorization").contains("Token=\"tok-123\""))
        assertFalse(stream.toString().contains("tok-123"))
        val asked = server.takeRequest()
        assertEquals("/Items/m-0/PlaybackInfo", asked.requestUrl!!.encodedPath)
        val body = asked.json()
        assertEquals("u-1", body["UserId"]!!.jsonPrimitive.content)
        val direct = body["DeviceProfile"]!!.jsonObject["DirectPlayProfiles"].toString()
        assertTrue(direct.contains("h264,hevc"))
        assertTrue(body["DeviceProfile"]!!.jsonObject.containsKey("CodecProfiles"))
        // Every part the player loads goes to the same play.
        source.stream(id(MediaId.Kind.Video, "m-0"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun otherwiseTheServersAdaptiveTranscodeIsPlayed() = runBlocking {
        answer(JellyfinCanned.transcode)
        val stream = source().stream(id(MediaId.Kind.Video, "m-0"))!!
        assertEquals(JellyfinSource.HLS, stream.type)
        assertTrue(stream.uri.startsWith(server.url("/videos/m-0/master.m3u8").toString().substringBefore('?')))
        // The player fetches the playlists itself, so the token rides in the address here.
        assertTrue(stream.uri.contains("ApiKey=tok-123"))
    }

    @Test
    fun anItemTheServerWillNotPlayHasNoStream() = runBlocking {
        answer(JellyfinCanned.notAllowed)
        assertNull(source().stream(id(MediaId.Kind.Video, "m-0")))
    }

    @Test
    fun playingIsReportedUnderThePlaysSession() = runBlocking {
        answer(JellyfinCanned.directPlay)
        val source = source()
        val film = id(MediaId.Kind.Video, "m-0")
        source.stream(film)
        server.takeRequest()
        answer("", code = 204)
        answer("", code = 204)
        answer("", code = 204)
        source.report(film, PlayReport(PlayReport.Stage.Started, 1_000, paused = false))
        source.report(film, PlayReport(PlayReport.Stage.Progress, 61_000, paused = true))
        val revision = source.revision.value
        source.report(film, PlayReport(PlayReport.Stage.Stopped, 62_500, paused = true))

        val started = server.takeRequest()
        assertEquals("/Sessions/Playing", started.requestUrl!!.encodedPath)
        val startBody = started.json()
        assertEquals("ps-1", startBody["PlaySessionId"]!!.jsonPrimitive.content)
        assertEquals("ms-1", startBody["MediaSourceId"]!!.jsonPrimitive.content)
        assertEquals(10_000_000L, startBody["PositionTicks"]!!.jsonPrimitive.long)
        assertEquals("DirectPlay", startBody["PlayMethod"]!!.jsonPrimitive.content)
        val progress = server.takeRequest()
        assertEquals("/Sessions/Playing/Progress", progress.requestUrl!!.encodedPath)
        assertEquals("true", progress.json()["IsPaused"]!!.jsonPrimitive.content)
        val stopped = server.takeRequest()
        assertEquals("/Sessions/Playing/Stopped", stopped.requestUrl!!.encodedPath)
        assertEquals(625_000_000L, stopped.json()["PositionTicks"]!!.jsonPrimitive.long)
        // Lists are asked again so the place left off shows, and the next play asks afresh.
        assertTrue(source.revision.value > revision)
        answer(JellyfinCanned.directPlay)
        source.stream(film)
        assertEquals("/Items/m-0/PlaybackInfo", server.takeRequest().requestUrl!!.encodedPath)
    }

    @Test
    fun coversNameTheirPictureAndCarryNoToken() = runBlocking {
        val cover = source().cover(LateAddress.art("jellyfin-1", "m-0/tag0"), 256)!!
        assertTrue(cover.uri.contains("/Items/m-0/Images/Primary"))
        assertTrue(cover.uri.contains("tag=tag0"))
        assertTrue(cover.uri.contains("maxWidth=256"))
        assertTrue(cover.headers.isEmpty())
        assertNull(source().cover(LateAddress.art("other", "m-0/tag0"), 256))
    }

    @Test
    fun transcodeAddressesKeepTheServersPathAndAnyKeyAlreadyThere() {
        assertEquals(
            "https://example.org/jellyfin/videos/1/master.m3u8?a=b&ApiKey=t",
            JellyfinSource.transcodeUrl("https://example.org/jellyfin/", "/videos/1/master.m3u8?a=b", "t"),
        )
        assertEquals(
            "https://example.org/videos/1/master.m3u8?api_key=x",
            JellyfinSource.transcodeUrl("https://example.org/", "/videos/1/master.m3u8?api_key=x", "t"),
        )
    }
}
