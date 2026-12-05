package io.github.xerootg.zunelauncher.sources.subsonic

import io.github.xerootg.zunelauncher.media.LateAddress
import io.github.xerootg.zunelauncher.media.MarketGenre
import io.github.xerootg.zunelauncher.media.MarketPage
import io.github.xerootg.zunelauncher.media.MarketResult
import io.github.xerootg.zunelauncher.media.MarketShelf
import io.github.xerootg.zunelauncher.media.MarketTrouble
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.NotOffered
import io.github.xerootg.zunelauncher.media.PageAsk
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class SubsonicMarketTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
    private val auth = SubsonicAuth.Token("owner", "abcdef", SubsonicAuth.tokenFor("hunter2", "abcdef"))

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun stop() = server.shutdown()

    private fun market(signedIn: Boolean = true) =
        SubsonicSource("subsonic-1", SubsonicClient(http, server.url("/"), auth.takeIf { signedIn }), warn = {}).market("Home server")

    private fun answer(body: String) = server.enqueue(MockResponse().setBody(body).setHeader("Content-Type", "application/json"))

    private fun <T> found(result: MarketResult<T>): T = (result as MarketResult.Found).value

    private val searchAnswer = """{"subsonic-response":{"status":"ok","version":"1.16.1","searchResult3":{
        "artist":[{"id":"ar-1","name":"Air","albumCount":2,"coverArt":"ar-1"},{"id":"","name":"Nobody"}],
        "album":[{"id":"al-1","name":"Moon Safari","artist":"Air","year":1998,"songCount":10,"coverArt":"al-1"}],
        "song":[{"id":"s-1","title":"La Femme d'Argent","album":"Moon Safari","albumId":"al-1","artist":"Air","artistId":"ar-1","duration":429,"coverArt":"al-1"},
                {"id":"v-1","title":"A clip","isVideo":true}]
    }}}"""

    @Test
    fun theProviderIsTheAccountUnderItsLabel() {
        val market = market()
        assertEquals("subsonic-1", market.id)
        assertEquals("Home server", market.name)
        assertTrue(market.music != null && market.details != null && market.search != null)
        assertEquals(null, market.apps)
    }

    @Test
    fun newReleasesAreTheNewestAlbumsAPageAtATime() = runBlocking {
        answer(Canned.albumList("A", "B"))
        val page = found(market().music!!.newReleases(PageAsk(40, 2)))
        assertEquals(listOf("A", "B"), page.items.map { it.title })
        // A full page may have more after it.
        assertTrue(page.more)
        val url = server.takeRequest().requestUrl!!
        assertEquals("/rest/getAlbumList2.view", url.encodedPath)
        assertEquals("newest", url.queryParameter("type"))
        assertEquals("2", url.queryParameter("size"))
        assertEquals("40", url.queryParameter("offset"))
        // Covers are late addresses, with nothing that signs a request in them.
        val art = page.items[0].artwork!!
        assertFalse(art.contains("abcdef"))
        assertEquals("subsonic-1", LateAddress.artSourceOf(art))
    }

    @Test
    fun aShortPageIsTheEnd() = runBlocking {
        answer(Canned.albumList("A"))
        assertFalse(found(market().music!!.topAlbums(PageAsk(0, 5))).more)
        assertEquals("frequent", server.takeRequest().requestUrl!!.queryParameter("type"))
    }

    @Test
    fun picksAreOneRandomPage() = runBlocking {
        answer(Canned.albumList("A", "B"))
        val market = market()
        val page = found(market.music!!.picks(PageAsk(0, 2)))
        assertEquals(2, page.items.size)
        assertFalse(page.more)
        assertEquals("random", server.takeRequest().requestUrl!!.queryParameter("type"))
        // Read on, there is nothing more, and the server is not asked.
        assertEquals(MarketPage(emptyList<Any>(), false), found(market.music!!.picks(PageAsk(2, 2))))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun topSongsAreNotOffered() = runBlocking {
        assertEquals(NotOffered, market().music!!.topSongs(PageAsk()))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun genresArePagedInNameOrderFromOneAnswer() = runBlocking {
        answer(Canned.genres)
        val market = market()
        val first = found(market.music!!.genres(PageAsk(0, 1)))
        assertEquals(listOf("Electronic"), first.items.map { it.name })
        assertTrue(first.more)
        // The second page comes from the kept answer.
        val second = found(market.music!!.genres(PageAsk(1, 1)))
        assertEquals(listOf("Rock"), second.items.map { it.name })
        assertFalse(second.more)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aGenresAlbumsAndSongsAreAskedByName() = runBlocking {
        val rock = MarketGenre("Rock", "Rock")
        answer(Canned.albumList("A"))
        answer(Canned.songs("songsByGenre", "One", "Clip", videos = setOf("Clip")))
        val market = market()
        assertEquals(listOf("A"), found(market.music!!.genreAlbums(rock, PageAsk(0, 10))).items.map { it.title })
        val albums = server.takeRequest().requestUrl!!
        assertEquals("byGenre", albums.queryParameter("type"))
        assertEquals("Rock", albums.queryParameter("genre"))
        val songs = found(market.music!!.genreSongs(rock, PageAsk(0, 10)))
        // Videos are left out.
        assertEquals(listOf("One"), songs.items.map { it.title })
        val request = server.takeRequest().requestUrl!!
        assertEquals("/rest/getSongsByGenre.view", request.encodedPath)
        assertEquals("Rock", request.queryParameter("genre"))
        assertEquals("10", request.queryParameter("count"))
    }

    @Test
    fun aVideoLeftOutDoesNotMakeTheNextPageRepeatASong() = runBlocking {
        val rock = MarketGenre("Rock", "Rock")
        // A full page of two, one of them a video, then the rest.
        answer(Canned.songs("songsByGenre", "One", "Clip", videos = setOf("Clip")))
        answer(Canned.songs("songsByGenre", "Two"))
        val market = market()
        val shelf = MarketShelf(listOf(market), count = 2) { provider, page -> provider.music?.genreSongs(rock, page) }
        shelf.load()
        shelf.more(market.id)
        assertEquals("0", server.takeRequest().requestUrl!!.queryParameter("offset"))
        // The server's next place is two on, though only one song was shown.
        assertEquals("2", server.takeRequest().requestUrl!!.queryParameter("offset"))
        val part = shelf.parts.value!!.single()
        assertEquals(listOf("One", "Two"), part.items.map { it.title })
        assertFalse(part.more)
    }

    @Test
    fun theProviderLastsAsLongAsItsSourceAndLabel() {
        val source = SubsonicSource("subsonic-1", SubsonicClient(http, server.url("/"), auth), warn = {})
        val first = source.market("Home server")
        assertTrue(first === source.market("Home server"))
        assertEquals("Elsewhere", source.market("Elsewhere").name)
    }

    @Test
    fun anAlbumsSongsPlayFromTheLibraryInAlbumOrder() = runBlocking {
        answer(Canned.album)
        val details = found(market().details!!.album("al-2"))
        assertEquals("Talkie Walkie", details.album.title)
        assertEquals(2004, details.album.year)
        assertEquals(listOf("Venus", "Alpha Beta Gaga", "Bonus"), details.songs.map { it.title })
        val track = details.songs[0].track!!
        // The library's own track, with its late address: played exactly as from the library.
        assertEquals(MediaId("subsonic-1", MediaId.Kind.Track, "s-2"), track.id)
        assertEquals(track.id, LateAddress.mediaOf(track.uri))
        assertFalse(track.uri.contains("abcdef"))
        assertEquals("/rest/getAlbum.view", server.takeRequest().requestUrl!!.encodedPath)
    }

    @Test
    fun aSongLinksToItsArtistInTheLibrary() = runBlocking {
        answer(
            """{"subsonic-response":{"status":"ok","version":"1.16.1","song":
            {"id":"s-1","title":"Venus","album":"Talkie Walkie","albumId":"al-2","artist":"Air","artistId":"ar-1","duration":239}}}""",
        )
        val song = found(market().details!!.song("s-1"))
        assertEquals("Venus", song.title)
        assertEquals("al-2", song.albumKey)
        assertEquals(MediaId("subsonic-1", MediaId.Kind.Artist, "ar-1"), song.artistLink!!.id)
        assertEquals("s-1", server.takeRequest().requestUrl!!.queryParameter("id"))
    }

    @Test
    fun searchAsksForOneKindOfResultAtATime() = runBlocking {
        answer(searchAnswer)
        answer(searchAnswer)
        answer(searchAnswer)
        val search = market().search!!
        assertEquals(listOf("Moon Safari"), found(search.albums("air", PageAsk(0, 20))).items.map { it.title })
        val albums = server.takeRequest().requestUrl!!
        assertEquals("/rest/search3.view", albums.encodedPath)
        assertEquals("air", albums.queryParameter("query"))
        assertEquals("20", albums.queryParameter("albumCount"))
        assertEquals("0", albums.queryParameter("artistCount"))
        assertEquals("0", albums.queryParameter("songCount"))

        // An artist without an id cannot be opened, so it is left out.
        val artists = found(search.artists("air", PageAsk(20, 20)))
        assertEquals(listOf("Air"), artists.items.map { it.name })
        assertEquals(MediaId("subsonic-1", MediaId.Kind.Artist, "ar-1"), artists.items[0].artist!!.id)
        assertEquals("20", server.takeRequest().requestUrl!!.queryParameter("artistOffset"))

        val songs = found(search.songs("air", PageAsk(0, 20)))
        assertEquals(listOf("La Femme d'Argent"), songs.items.map { it.title })
        assertEquals("0", server.takeRequest().requestUrl!!.queryParameter("albumCount"))
    }

    @Test
    fun signedOutAsksNothingAndSaysSo() = runBlocking {
        assertEquals(MarketResult.Refused(MarketTrouble.SignedOut), market(signedIn = false).music!!.newReleases(PageAsk()))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun aRefusedSignInIsNotSignedIn() = runBlocking {
        answer(Canned.wrongPassword)
        assertEquals(MarketResult.Refused(MarketTrouble.SignedOut), market().music!!.newReleases(PageAsk()))
    }

    @Test
    fun anErrorIsFailedAndNoAnswerIsUnreachable() = runBlocking {
        answer(Canned.notFound)
        val market = market()
        assertEquals(MarketResult.Refused(MarketTrouble.Failed), market.details!!.album("missing"))
        server.shutdown()
        assertEquals(MarketResult.Refused(MarketTrouble.Unreachable), market.music!!.newReleases(PageAsk()))
    }
}
