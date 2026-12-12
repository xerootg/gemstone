package io.github.xerootg.gemstone.media

import android.app.Application
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A queued item read back for the screens must say what the item said when it was queued. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MediaItemsTest {
    private val track = Track(
        id = MediaId("subsonic-1", MediaId.Kind.Track, "s-1"),
        title = "Teardrop",
        artist = "Massive Attack",
        artistId = null,
        album = "Mezzanine",
        albumId = null,
        disc = 1,
        trackNumber = 3,
        durationMs = 330_000,
        artwork = "late:subsonic-1:cover-7",
        uri = "late:subsonic-1:stream-s-1",
    )

    @Test
    fun aTrackReadsBackAsItWasQueued() {
        val back = track.toMediaItem().toPlayable()!!
        assertEquals(track.id, back.id)
        assertEquals("Teardrop", back.title)
        assertEquals("Massive Attack", back.subtitle)
        assertEquals("Mezzanine", back.album)
        assertEquals(track.artwork, back.artwork)
        assertEquals(track.uri, back.uri)
        assertEquals(330_000L, back.durationMs)
        assertFalse(back.spoken)
        assertNull(back.artistId)
        assertNull(back.albumId)
    }

    @Test
    fun aTracksLinkedArtistAndAlbumReadBack() {
        val artist = MediaId("subsonic-1", MediaId.Kind.Artist, "ar-9")
        val album = MediaId("subsonic-1", MediaId.Kind.Album, "al-4")
        val back = track.copy(artistId = artist, albumId = album).toMediaItem().toPlayable()!!
        assertEquals(artist, back.artistId)
        assertEquals(album, back.albumId)
    }

    @Test
    fun theSessionIsToldTheKindOfItem() {
        val episode = Episode(MediaId("feeds", MediaId.Kind.Episode, "e-1"), "Pilot", "A Show", 0, 60_000, null, "https://example.org/e.mp3")
        val book = Book(MediaId("abs-1", MediaId.Kind.Book, "b-1"), "A Book", "An Author", "A Reader", 1_000, null, "late:abs-1:b-1")
        assertEquals(MediaMetadata.MEDIA_TYPE_MUSIC, track.toMediaItem().mediaMetadata.mediaType)
        assertEquals(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE, episode.toMediaItem().mediaMetadata.mediaType)
        assertEquals(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK, book.toMediaItem().mediaMetadata.mediaType)
        // Spoken word stays spoken on the way back, so the player plays it in order and once.
        assertTrue(episode.toMediaItem().toPlayable()!!.spoken)
        assertTrue(book.toMediaItem().toPlayable()!!.spoken)
        assertEquals("A Show", episode.toMediaItem().toPlayable()!!.subtitle)
    }

    @Test
    fun aVideosPictureIsKeptOutOfTheSessionsSightButReadsBack() {
        val video = Video(MediaId("local", MediaId.Kind.Video, "v-1"), "Clip", 5_000, "content://media/video/1", "content://media/video/1")
        val item = video.toMediaItem()
        assertNull(item.mediaMetadata.artworkUri)
        assertEquals(MediaMetadata.MEDIA_TYPE_VIDEO, item.mediaMetadata.mediaType)
        assertEquals("content://media/video/1", item.toPlayable()!!.artwork)
    }

    @Test
    fun theStreamSurvivesTheTripToTheSession() {
        // A controller's item reaches the session without its own address; it is put back from the request.
        val arrived = track.toMediaItem().buildUpon().setUri(null as String?).build()
        assertNull(arrived.localConfiguration)
        assertEquals(track.uri, arrived.toPlayable()!!.uri)
        assertEquals(track.uri, arrived.withPlayableUri()!!.localConfiguration!!.uri.toString())
    }

    @Test
    fun onlyAChosenStartIsMarkedPlaced() {
        assertTrue(track.toMediaItem(placed = true).placed)
        assertFalse(track.toMediaItem().placed)
    }

    @Test
    fun anItemThisAppDidNotQueueReadsAsNothing() {
        assertNull(MediaItem.Builder().setMediaId("someone-else").build().toPlayable())
    }
}
