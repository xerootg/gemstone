package io.github.xerootg.zunelauncher.sources.ytmusic

import io.github.xerootg.zunelauncher.media.LateAddress
import io.github.xerootg.zunelauncher.media.MarketResult
import io.github.xerootg.zunelauncher.media.MarketTrouble
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Looking an artist up by name, against answers written by hand. */
class YtMusicArtistTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun stop() = server.shutdown()

    private fun market() = YtMusicMarket(YtMusicClient(http, server.url("/youtubei/v1/"), Locale.UK))

    private fun answer(body: String) = server.enqueue(MockResponse().setBody(body).setHeader("Content-Type", "application/json"))

    private fun body() = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject

    @Test
    fun theOneArtistOfThatNameIsReadFromTheirPage() = runBlocking {
        answer(YtCanned.artistsFound("Air Supply" to "UC-supply", "AIR" to "UC-air"))
        answer(YtCanned.artistPage("Air"))
        val details = (market().artist("air") as MarketResult.Found).value!!
        // Searched among artists, then the one page that matched was read.
        val search = body()
        assertEquals("air", search.at("query").str())
        assertEquals(YtMusicInterface.SEARCH_ARTISTS, search.at("params").str())
        assertEquals("UC-air", body().at("browseId").str())
        assertEquals(2, server.requestCount)

        assertEquals("Air", details.name)
        assertEquals("Air are a French duo.", details.description)
        // One picture in both of its sizes, smallest first, each through the source.
        val sizes = details.pictures.single().sizes
        assertEquals(listOf("https://lh3.googleusercontent.com/air-face=w540-h225", "https://lh3.googleusercontent.com/air-face=w1080-h450"), sizes.map { LateAddress.artKeyOf(it) })
        assertEquals(YtMusicSource.NAME, LateAddress.artSourceOf(details.pictures.single().largest))
        // Their own albums and singles, never one they only appear on, each credited to them.
        assertEquals(listOf("Moon Safari", "Talkie Walkie", "Kelly Watch the Stars"), details.albums.map { it.title })
        assertEquals(setOf("Air"), details.albums.map { it.artist }.toSet())
        assertEquals("MPREb_a1", details.albums[0].key)
        // Songs play as any of the catalogue's do; one listing no artist is theirs.
        assertEquals(listOf("Sexy Boy", "Playground Love"), details.songs.map { it.title })
        assertEquals(listOf("Air", "Air"), details.songs.map { it.artist })
        assertEquals("Moon Safari", details.songs[0].album)
        assertEquals(LateAddress.media(details.songs[0].track!!.id), details.songs[0].track!!.uri)
        assertEquals(listOf("Daft Punk", "Phoenix"), details.related.map { it.name })
        assertNull(details.related[0].artist)
    }

    @Test
    fun aNameSharedByTwoArtistsIsNotFoundAndNoPageIsRead() = runBlocking {
        answer(YtCanned.artistsFound("Low" to "UC-low-1", "LOW" to "UC-low-2"))
        assertEquals(MarketResult.Found(null), market().artist("Low"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aNearMissIsNotFound() = runBlocking {
        answer(YtCanned.artistsFound("Ten Years" to "UC-ten", "10 Years After" to "UC-after"))
        assertEquals(MarketResult.Found(null), market().artist("10 Years"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aPageOfAnotherNameIsNotFound() = runBlocking {
        answer(YtCanned.artistsFound("Air" to "UC-air"))
        answer(YtCanned.artistPage("Air Supply"))
        assertEquals(MarketResult.Found(null), market().artist("Air"))
    }

    @Test
    fun nothingFoundIsNotFound() = runBlocking {
        answer(YtCanned.searchNothing)
        assertEquals(MarketResult.Found(null), market().artist("Nobody"))
    }

    @Test
    fun aChangedPageSaysTheProviderNeedsAnUpdate() = runBlocking {
        answer(YtCanned.artistsFound("Air" to "UC-air"))
        answer(YtCanned.artistRenamedHeader)
        assertEquals(MarketResult.Refused(MarketTrouble.NeedsUpdate), market().artist("Air"))
    }

    @Test
    fun askingAgainAfterAChangedPageAsksTheServiceAgain() = runBlocking {
        answer(YtCanned.artistsFound("Air" to "UC-air"))
        answer(YtCanned.artistRenamedHeader)
        val market = market()
        assertEquals(MarketResult.Refused(MarketTrouble.NeedsUpdate), market.artist("Air"))
        // The turned-down page is not kept: the search is, and the page is asked for afresh.
        answer(YtCanned.artistPage("Air"))
        assertEquals("Air", (market.artist("Air") as MarketResult.Found).value!!.name)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun anAlbumsShelfOfUnknownTilesSaysTheProviderNeedsAnUpdate() = runBlocking {
        answer(YtCanned.artistsFound("Air" to "UC-air"))
        answer(YtCanned.artistRenamedRecords)
        assertEquals(MarketResult.Refused(MarketTrouble.NeedsUpdate), market().artist("Air"))
    }

    @Test
    fun aTopSongsAlbumInTheFourthColumnIsFound() = runBlocking {
        answer(YtCanned.artistsFound("Air" to "UC-air"))
        answer(YtCanned.artistFourColumnSongs)
        val song = (market().artist("Air") as MarketResult.Found).value!!.songs.single()
        assertEquals("Moon Safari", song.album)
        assertEquals("MPREb_a1", song.albumKey)
    }

    @Test
    fun aSecondArtistOfTheNameOnTheNextPageMakesItNotFound() = runBlocking {
        answer(YtCanned.artistsFoundWithMore("Air" to "UC-air"))
        answer(YtCanned.artistsFoundMore("AIR" to "UC-air-2"))
        assertEquals(MarketResult.Found(null), market().artist("Air"))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun theNextPageIsReadOnlyWhenThisOneHasTheName() = runBlocking {
        answer(YtCanned.artistsFoundWithMore("Air Supply" to "UC-supply"))
        assertEquals(MarketResult.Found(null), market().artist("Air"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aServiceThatCannotBeReachedSaysSo() = runBlocking {
        server.shutdown()
        assertEquals(MarketResult.Refused(MarketTrouble.Unreachable), market().artist("Air"))
    }
}
