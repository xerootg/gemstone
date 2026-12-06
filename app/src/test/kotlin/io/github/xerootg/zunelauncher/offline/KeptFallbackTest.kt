package io.github.xerootg.zunelauncher.offline

import io.github.xerootg.zunelauncher.media.Album
import io.github.xerootg.zunelauncher.media.Artist
import io.github.xerootg.zunelauncher.media.Genre
import io.github.xerootg.zunelauncher.media.LateAddress
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.MediaSource
import io.github.xerootg.zunelauncher.media.Shelf
import io.github.xerootg.zunelauncher.media.SourceAccess
import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.media.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeptFallbackTest {
    private val name = "subsonic-1"
    private val songId = MediaId(name, MediaId.Kind.Track, "a")
    private val albumId = MediaId(name, MediaId.Kind.Album, "al")
    private val song = Track(songId, "song", "artist", null, "album", albumId, null, null, 1000, null, LateAddress.media(songId))

    private class Server(override val name: String) : MediaSource {
        override val shelves = setOf(Shelf.Music)
        override val access = MutableStateFlow(SourceAccess(audio = true, video = false))
        override val revision = MutableStateFlow(0)
        var tracks = emptyList<Track>()

        override suspend fun artists() = emptyList<Artist>()
        override suspend fun albums(within: MediaId, limit: Int) = emptyList<Album>()
        override suspend fun albumPage(from: Int, count: Int) = emptyList<Album>()
        override suspend fun tracks(within: MediaId) = tracks
        override suspend fun trackPage(from: Int, count: Int) = tracks.drop(from).take(count)
        override suspend fun genres() = emptyList<Genre>()
    }

    private val book = MutableStateFlow(KeptBook().keep(listOf(KeptItem.of(song)), KeptGroup(albumId.encoded, "album", "artist")))

    @Test
    fun offlineTheKeptSongsAndAlbumsAreListed() = runBlocking {
        val server = Server(name)
        val online = MutableStateFlow(false)
        KeptFallback(server, book, online).use { lists ->
            assertEquals(listOf(song), lists.trackPage(0, 10))
            assertEquals(listOf(albumId), lists.albumPage(0, 10).map { it.id })
            assertEquals(listOf(song), lists.tracks(albumId))
        }
    }

    @Test
    fun aServerThatCannotBeReachedFallsBackToo() = runBlocking {
        val server = Server(name).apply { access.value = SourceAccess(audio = false, video = false, trouble = SourceTrouble.Unreachable) }
        KeptFallback(server, book, MutableStateFlow(true)).use { assertEquals(listOf(song), it.trackPage(0, 10)) }
    }

    @Test
    fun aServerThatAnswersOrTurnsTheSignInDownShowsItsOwnAnswer() = runBlocking {
        val refusing = Server(name).apply { access.value = SourceAccess(audio = false, video = false, trouble = SourceTrouble.WrongSignIn) }
        KeptFallback(refusing, book, MutableStateFlow(true)).use { assertTrue(it.trackPage(0, 10).isEmpty()) }
        val other = song.copy(id = MediaId(name, MediaId.Kind.Track, "b"), title = "other")
        val answering = Server(name).apply { tracks = listOf(other) }
        KeptFallback(answering, book, MutableStateFlow(false)).use { assertEquals(listOf(other), it.trackPage(0, 10)) }
    }

    @Test
    fun anotherSourcesKeptItemsAreNotListed() = runBlocking {
        KeptFallback(Server("audiobookshelf-2"), book, MutableStateFlow(false)).use { assertTrue(it.trackPage(0, 10).isEmpty()) }
    }
}
