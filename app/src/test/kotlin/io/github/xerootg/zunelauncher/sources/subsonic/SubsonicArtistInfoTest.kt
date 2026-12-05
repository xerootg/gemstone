package io.github.xerootg.zunelauncher.sources.subsonic

import io.github.xerootg.zunelauncher.media.LateAddress
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.SourceTrouble
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class SubsonicArtistInfoTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
    private val auth = SubsonicAuth.Token("owner", "abcdef", SubsonicAuth.tokenFor("hunter2", "abcdef"))

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun stop() = server.shutdown()

    private fun source(signedIn: Boolean = true) =
        SubsonicSource("subsonic-1", SubsonicClient(http, server.url("/"), auth.takeIf { signedIn }), {}) { 1_000_000L }

    private fun answer(body: String) = server.enqueue(MockResponse().setBody(body).setHeader("Content-Type", "application/json"))

    private fun id(kind: MediaId.Kind, key: String) = MediaId("subsonic-1", kind, key)

    private val air = id(MediaId.Kind.Artist, "ar-1")

    @Test
    fun theAnswerIsMappedToPlainTextLatePicturesAndRelatedArtists() = runBlocking {
        answer(Canned.artistInfo)
        answer(Canned.artistsWithSimilar)
        val info = source().artistInfo(air)!!
        assertEquals("Air are a French duo & more.", info.biography)

        // One picture, named late: no address from the answer, and nothing that signs a request.
        val picture = info.pictures.single()
        assertEquals("subsonic-1", LateAddress.artSourceOf(picture))
        assertFalse(picture.contains("secret") || picture.contains("images.example.org") || picture.contains("abcdef"))

        // The nameless one is dropped; the rest keep the server's order.
        assertEquals(listOf("Björk", "Daft Punk", "Phoenix"), info.related.map { it.name })
        val (bjork, daft, phoenix) = info.related
        assertEquals(id(MediaId.Kind.Artist, "ar-2"), bjork.artist?.id)
        assertEquals(3, bjork.artist?.albumCount)
        assertEquals("ar-2", LateAddress.artKeyOf(bjork.picture!!))
        assertEquals(id(MediaId.Kind.Artist, "ar-3"), daft.artist?.id)
        assertNull(phoenix.artist)
        for (late in listOfNotNull(daft.picture, phoenix.picture)) assertFalse(late.contains("images.example.org"))

        val request = server.takeRequest().requestUrl!!
        assertEquals("/rest/getArtistInfo2.view", request.encodedPath)
        assertEquals("ar-1", request.queryParameter("id"))
        assertEquals("true", request.queryParameter("includeNotPresent"))
        assertEquals("/rest/getArtists.view", server.takeRequest().requestUrl!!.encodedPath)
    }

    @Test
    fun missingFieldsMeanNothingKnownAndNoLibraryLookup() = runBlocking {
        answer(Canned.emptyArtistInfo)
        val info = source().artistInfo(air)!!
        assertEquals("", info.biography)
        assertTrue(info.pictures.isEmpty())
        assertTrue(info.related.isEmpty())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aTrackAsksForItsArtist() = runBlocking {
        answer(Canned.song)
        answer(Canned.emptyArtistInfo)
        val source = source()
        assertTrue(source.knowsArtists(id(MediaId.Kind.Track, "s-2")))
        source.artistInfo(id(MediaId.Kind.Track, "s-2"))
        assertEquals("s-2", server.takeRequest().requestUrl!!.queryParameter("id"))
        val info = server.takeRequest().requestUrl!!
        assertEquals("/rest/getArtistInfo2.view", info.encodedPath)
        assertEquals("ar-1", info.queryParameter("id"))
    }

    @Test
    fun picturesResolveToTheSizeAskedAndOnlyThen() = runBlocking {
        answer(Canned.artistInfo)
        answer(Canned.artistsWithSimilar)
        val source = source()
        val info = source.artistInfo(air)!!
        // The answer is kept, so resolving asks nothing more.
        assertEquals("https://images.example.org/air/300.jpg?t=secret", source.cover(info.pictures[0], 600)?.uri)
        assertEquals("https://images.example.org/air/34.jpg?t=secret", source.cover(info.pictures[0], 20)?.uri)
        assertEquals("https://images.example.org/daft.jpg", source.cover(info.related[1].picture!!, 600)?.uri)
        assertEquals("https://images.example.org/phoenix.jpg", source.cover(info.related[2].picture!!, 600)?.uri)
        assertEquals(2, server.requestCount)
        // A cover the server keeps itself is still its own call.
        val cover = source.cover(info.related[0].picture!!, 128)!!.uri
        assertTrue(cover.contains("/rest/getCoverArt.view") && cover.contains("id=ar-2"))
    }

    @Test
    fun anAddressThatIsNotTheWebIsNoPicture() = runBlocking {
        answer("""{"subsonic-response":{"status":"ok","version":"1.16.1","artistInfo2":{"largeImageUrl":"file:///etc/passwd"}}}""")
        val source = source()
        val picture = source.artistInfo(air)!!.pictures.single()
        assertNull(source.cover(picture, 300))
    }

    @Test
    fun anErrorAboutTheArtistIsNoInfoAndLeavesTheServerAlone() = runBlocking {
        answer(Canned.notFound)
        val source = source()
        assertNull(source.artistInfo(air))
        assertNull(source.access.value.trouble)
    }

    @Test
    fun aDeadServerIsNoInfoAndSaysWhy() = runBlocking {
        val source = source()
        server.shutdown()
        assertNull(source.artistInfo(air))
        assertEquals(SourceTrouble.Unreachable, source.access.value.trouble)
    }

    @Test
    fun signedOutAsksNothing() = runBlocking {
        assertNull(source(signedIn = false).artistInfo(air))
        assertFalse(source().knowsArtists(MediaId("local", MediaId.Kind.Artist, "1")))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun pictureKeysRoundTripAndStayApartFromCoverIds() {
        val own = InfoPicture("ar/1")
        val similar = InfoPicture("ar-1", "AC/DC ~ 100%")
        assertEquals(own, InfoPicture.parse(own.key()))
        assertEquals(similar, InfoPicture.parse(similar.key()))
        assertNull(InfoPicture.parse("ar-1"))
        assertNull(InfoPicture.parse("al-2"))
    }

    @Test
    fun theSmallestPictureLargeEnoughIsChosen() {
        val all = ArtistInfoEntry(smallImageUrl = "s", mediumImageUrl = "m", largeImageUrl = "l")
        assertEquals("s", SubsonicMapping.pictureFor(all, 30))
        assertEquals("m", SubsonicMapping.pictureFor(all, 64))
        assertEquals("l", SubsonicMapping.pictureFor(all, 65))
        // Too small is better than nothing.
        assertEquals("m", SubsonicMapping.pictureFor(ArtistInfoEntry(smallImageUrl = "s", mediumImageUrl = "m", largeImageUrl = " "), 500))
        assertNull(SubsonicMapping.pictureFor(ArtistInfoEntry(), 100))
    }
}
