package io.github.xerootg.zunelauncher.sources.ytmusic

import io.github.xerootg.zunelauncher.media.LateAddress
import io.github.xerootg.zunelauncher.media.MarketMix
import io.github.xerootg.zunelauncher.media.MarketResult
import io.github.xerootg.zunelauncher.media.MarketTrouble
import io.github.xerootg.zunelauncher.media.MediaId
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Mixes from a song and from an artist, and more of them, against answers written by hand. */
class YtMusicMixTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun stop() = server.shutdown()

    private fun market(off: Boolean = false, holder: YtSessionHolder? = null) =
        YtMusicMarket(YtMusicClient(http, server.url("/youtubei/v1/"), Locale.UK, off = AtomicBoolean(off), holder = holder, signs = { true }))

    private fun answer(body: String) = server.enqueue(MockResponse().setBody(body).setHeader("Content-Type", "application/json"))

    private fun taken(): Pair<RecordedRequest, JsonObject> = server.takeRequest().let { it to Json.parseToJsonElement(it.body.readUtf8()).jsonObject }

    private fun found(result: MarketResult<MarketMix?>): MarketMix = (result as MarketResult.Found).value!!

    private val airMix = listOf("s-1" to "La Femme d'Argent", "m-2" to "Sexy Boy", "m-3" to "Cherry Blossom Girl")

    @Test
    fun aSongsMixIsAskedForAsTheSongsOwnRadio() = runBlocking {
        answer(YtCanned.mix(airMix, "Air", token = "radio-more-1"))
        val mix = found(market().songMix("s-1"))
        val (request, body) = taken()
        assertTrue(request.path!!.startsWith("/youtubei/v1/next"))
        assertEquals("s-1", body.at("videoId").str())
        assertEquals("RDAMVMs-1", body.at("playlistId").str())
        // Every song of the queue, the preview of what plays after it left out, each playing late.
        assertEquals(listOf("s-1", "m-2", "m-3"), mix.songs.map { it.id.key })
        assertEquals(listOf("La Femme d'Argent", "Sexy Boy", "Cherry Blossom Girl"), mix.songs.map { it.title })
        assertEquals(setOf("Air"), mix.songs.map { it.subtitle }.toSet())
        assertEquals(MediaId(YtMusicSource.NAME, MediaId.Kind.Track, "m-2"), mix.songs[1].id)
        assertEquals(LateAddress.media(mix.songs[1].id), mix.songs[1].uri)
        assertEquals("radio-more-1", mix.more)
    }

    @Test
    fun anArtistsMixIsAskedForUnderTheirPagesRadio() = runBlocking {
        answer(YtCanned.artistsFound("Air Supply" to "UC-supply", "AIR" to "UC-air"))
        answer(YtCanned.artistPageWithRadio("Air", "RDEMair"))
        answer(YtCanned.mix(airMix, "Air", token = "radio-more-1"))
        val mix = found(market().artistMix("air"))
        assertEquals(YtMusicInterface.SEARCH_ARTISTS, taken().second.at("params").str())
        assertEquals("UC-air", taken().second.at("browseId").str())
        val (request, body) = taken()
        assertTrue(request.path!!.startsWith("/youtubei/v1/next"))
        assertEquals("RDEMair", body.at("playlistId").str())
        assertEquals("wAEB", body.at("params").str())
        assertNull(body.at("videoId"))
        assertEquals(3, mix.songs.size)
        assertEquals("radio-more-1", mix.more)
    }

    @Test
    fun moreOfAMixIsAskedForWithItsToken() = runBlocking {
        answer(YtCanned.mixMore(listOf("m-4" to "Run", "m-5" to "Venus"), "Air", token = "radio-more-2"))
        answer(YtCanned.mixMore(listOf("m-6" to "Alone in Kyoto"), "Air", token = null))
        val market = market()
        val more = (market.moreMix("radio-more-1") as MarketResult.Found).value
        val (_, body) = taken()
        // The token goes in the body, and nothing else names the mix.
        assertEquals("radio-more-1", body.at("continuation").str())
        assertNull(body.at("playlistId"))
        assertEquals(listOf("m-4", "m-5"), more.songs.map { it.id.key })
        assertEquals("radio-more-2", more.more)
        // The last piece hands out no token: the mix has no more.
        val last = (market.moreMix("radio-more-2") as MarketResult.Found).value
        assertEquals(listOf("m-6"), last.songs.map { it.id.key })
        assertNull(last.more)
    }

    @Test
    fun aSongFromElsewhereSeedsTheMixOfItsSureMatch() = runBlocking {
        answer(
            YtCanned.songsFound(
                Triple("x-1", "Sexy Boy (Live)", "Air"),
                Triple("x-2", "Sexy Boy", "AIR"),
                Triple("x-3", "Sexy Boy", "Air"),
            ),
        )
        answer(YtCanned.mix(airMix, "Air", token = null))
        found(market().matchedSongMix("Sexy Boy", "Air"))
        val search = taken().second
        assertEquals("Sexy Boy Air", search.at("query").str())
        assertEquals(YtMusicInterface.SEARCH_SONGS, search.at("params").str())
        // The first song of that very title by that very artist, the live one passed over.
        assertEquals("RDAMVMx-2", taken().second.at("playlistId").str())
    }

    @Test
    fun aNearMissSeedsNothingAndNoMixIsAsked() = runBlocking {
        answer(YtCanned.songsFound(Triple("x-1", "Sexy Boy (Live)", "Air"), Triple("x-2", "Sexy Boy", "Air Supply")))
        assertEquals(MarketResult.Found(null), market().matchedSongMix("Sexy Boy", "Air"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun anUntaggedSongIsNeverSearchedFor() = runBlocking {
        assertEquals(MarketResult.Found(null), market().matchedSongMix("Track 01", "[Unknown Artist]"))
        assertEquals(MarketResult.Found(null), market().artistMix("Various Artists"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun anArtistNobodyIsSurelyNamedSeedsNothing() = runBlocking {
        answer(YtCanned.artistsFound("Low" to "UC-low-1", "LOW" to "UC-low-2"))
        assertEquals(MarketResult.Found(null), market().artistMix("Low"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun anArtistWhosePageOffersNoMixSaysSo() = runBlocking {
        answer(YtCanned.artistsFound("Air" to "UC-air"))
        answer(YtCanned.artistPage("Air"))
        assertEquals(MarketResult.Refused(MarketTrouble.NotOffered), market().artistMix("Air"))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun anAnswerThatNoLongerLooksAsExpectedNeedsAnUpdate() = runBlocking {
        answer(YtCanned.unexpected)
        assertEquals(MarketResult.Refused(MarketTrouble.NeedsUpdate), market().songMix("s-1"))
    }

    @Test
    fun aServiceOutOfReachIsSaidSo() = runBlocking {
        val market = market()
        server.shutdown()
        assertEquals(MarketResult.Refused(MarketTrouble.Unreachable), market.songMix("s-1"))
    }

    @Test
    fun switchedOffNothingIsAsked() = runBlocking {
        val market = market(off = true)
        assertEquals(MarketResult.Refused(MarketTrouble.Unreachable), market.songMix("s-1"))
        assertEquals(MarketResult.Refused(MarketTrouble.Unreachable), market.moreMix("radio-more-1"))
        assertEquals(MarketResult.Refused(MarketTrouble.Unreachable), market.matchedSongMix("Sexy Boy", "Air"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun signedInMixesAreTheAccountsAndSignedOutTheyAreAnyones() = runBlocking {
        answer(YtCanned.mix(airMix, "Air", token = "radio-more-1"))
        answer(YtCanned.mixMore(listOf("m-4" to "Run"), "Air", token = null))
        val signed = market(holder = Holder(YtSession(mapOf("SAPISID" to "made-up"), "Test Listener")))
        found(signed.songMix("s-1"))
        signed.moreMix("radio-more-1")
        repeat(2) {
            val (request, _) = taken()
            assertEquals("SAPISID=made-up", request.getHeader("Cookie"))
            assertTrue(request.getHeader("Authorization")!!.startsWith(YtMusicInterface.AUTH_SCHEME))
        }
        answer(YtCanned.mix(airMix, "Air", token = null))
        found(market(holder = Holder(null)).songMix("s-1"))
        val (anonymous, _) = taken()
        assertNull(anonymous.getHeader("Cookie"))
        assertNull(anonymous.getHeader("Authorization"))
    }

    private class Holder(private val held: YtSession?) : YtSessionHolder {
        override val generation = 1
        override suspend fun session() = held
        override fun rejected(session: YtSession) = Unit
        override fun heard(answer: JsonObject, generation: Int) = Unit
    }
}
