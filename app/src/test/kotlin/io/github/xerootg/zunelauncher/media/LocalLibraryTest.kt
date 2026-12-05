package io.github.xerootg.zunelauncher.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalLibraryTest {
    private fun row(
        id: Long,
        title: String? = "song $id",
        artist: String? = "artist",
        artistId: Long = 1,
        album: String? = "album",
        albumId: Long = 10,
        albumArtist: String? = null,
        track: Int = 0,
        genreId: Long? = null,
        genre: String? = null,
        year: Int = 0,
        fileName: String? = "file$id.flac",
    ) = AudioRow(id, title, fileName, artist, artistId, album, albumId, albumArtist, year, track, 1000L * id, genreId, genre)

    private fun library(vararg rows: AudioRow) =
        LocalLibrary("local", rows.toList(), trackUri = { "track/$it" }, albumArt = { "art/$it" })

    private fun id(kind: MediaId.Kind, key: Long) = MediaId("local", kind, key.toString())

    @Test
    fun cleansUntaggedValues() {
        assertNull(LocalLibrary.clean("<unknown>"))
        assertNull(LocalLibrary.clean("   "))
        assertNull(LocalLibrary.clean(null))
        assertEquals("Björk", LocalLibrary.clean(" Björk "))
    }

    @Test
    fun untitledTrackFallsBackToFileName() {
        val track = library(row(1, title = "<unknown>", fileName = "My Song.mp3")).tracks(null).single()
        assertEquals("My Song", track.title)
        assertEquals(LocalLibrary.UNKNOWN, library(row(2, title = null, fileName = null)).tracks(null).single().title)
    }

    @Test
    fun splitsPackedTrackNumbers() {
        assertEquals(2 to 3, LocalLibrary.splitTrack(2003))
        assertEquals(null to 7, LocalLibrary.splitTrack(7))
        assertEquals(null to null, LocalLibrary.splitTrack(0))
    }

    @Test
    fun trackCarriesIdsUriAndArtwork() {
        val track = library(row(5, artistId = 2, albumId = 20, track = 1004)).tracks(null).single()
        assertEquals(id(MediaId.Kind.Track, 5), track.id)
        assertEquals(id(MediaId.Kind.Artist, 2), track.artistId)
        assertEquals(id(MediaId.Kind.Album, 20), track.albumId)
        assertEquals("track/5", track.uri)
        assertEquals("art/20", track.artwork)
        assertEquals(1, track.disc)
        assertEquals(4, track.trackNumber)
    }

    @Test
    fun albumPlaysInDiscAndTrackOrder() {
        val lib = library(
            row(1, title = "a", track = 2001),
            row(2, title = "b", track = 1002),
            row(3, title = "c", track = 1001),
        )
        assertEquals(listOf("c", "b", "a"), lib.tracks(id(MediaId.Kind.Album, 10)).map { it.title })
        // Everything else is alphabetical.
        assertEquals(listOf("a", "b", "c"), lib.tracks(null).map { it.title })
    }

    @Test
    fun albumArtistPrefersTagThenSingleArtistThenVarious() {
        assertEquals("Band", LocalLibrary.albumArtistOf(listOf(row(1, albumArtist = "Band", artist = "Singer"))))
        assertEquals("Singer", LocalLibrary.albumArtistOf(listOf(row(1, artist = "Singer"), row(2, artist = "Singer"))))
        assertEquals(LocalLibrary.VARIOUS, LocalLibrary.albumArtistOf(listOf(row(1, artist = "A"), row(2, artist = "B"))))
        assertEquals(LocalLibrary.UNKNOWN, LocalLibrary.albumArtistOf(listOf(row(1, artist = "<unknown>"))))
    }

    @Test
    fun artistsCountAlbumsAndTracks() {
        val lib = library(
            row(1, artist = "zed", artistId = 1, albumId = 10),
            row(2, artist = "zed", artistId = 1, albumId = 11),
            row(3, artist = "Abba", artistId = 2, albumId = 12),
        )
        val artists = lib.artists()
        assertEquals(listOf("Abba", "zed"), artists.map { it.name })
        assertEquals(2, artists[1].albumCount)
        assertEquals(2, artists[1].trackCount)
    }

    @Test
    fun albumsByArtistIncludeCompilationsTheyAppearOn() {
        val lib = library(
            row(1, artistId = 1, albumId = 10, album = "Solo"),
            row(2, artistId = 1, albumId = 11, album = "Mix"),
            row(3, artistId = 2, albumId = 11, album = "Mix"),
            row(4, artistId = 2, albumId = 12, album = "Other"),
        )
        assertEquals(listOf("Mix", "Solo"), lib.albums(id(MediaId.Kind.Artist, 1)).map { it.title })
        assertEquals(3, lib.albums(null).size)
        assertEquals(2, lib.albums(null).first { it.title == "Mix" }.trackCount)
    }

    @Test
    fun albumYearIsLatestKnown() {
        val album = library(row(1, year = 0), row(2, year = 1999)).albums(null).single()
        assertEquals(1999, album.year)
        assertNull(library(row(1)).albums(null).single().year)
    }

    @Test
    fun genresSkipUntaggedAndFilterTracks() {
        val lib = library(
            row(1, genreId = 7, genre = "Jazz"),
            row(2, genreId = 7, genre = "Jazz"),
            row(3, genreId = 8, genre = "<unknown>"),
            row(4),
        )
        assertEquals(listOf(Genre(id(MediaId.Kind.Genre, 7), "Jazz")), lib.genres())
        assertEquals(2, lib.tracks(id(MediaId.Kind.Genre, 7)).size)
    }

    @Test
    fun idsFromAnotherSourceOrKindMatchNothing() {
        val lib = library(row(1))
        assertTrue(lib.tracks(MediaId("jellyfin", MediaId.Kind.Album, "10")).isEmpty())
        assertTrue(lib.tracks(id(MediaId.Kind.Track, 1)).isEmpty())
        assertTrue(lib.albums(MediaId("jellyfin", MediaId.Kind.Artist, "1")).isEmpty())
        assertTrue(lib.albums(id(MediaId.Kind.Album, 10)).isEmpty())
    }

    @Test
    fun genreAlbumsAreThoseHoldingItsSongsByName() {
        val lib = library(
            row(1, album = "Zed", albumId = 30, genreId = 7, genre = "Rock"),
            row(2, album = "Alpha", albumId = 20, genreId = 7, genre = "Rock"),
            row(3, album = "Other", albumId = 40, genreId = 8, genre = "Jazz"),
        )
        assertEquals(listOf("Alpha", "Zed"), lib.albums(id(MediaId.Kind.Genre, 7)).map { it.title })
        assertEquals(emptyList<Album>(), lib.albums(MediaId("elsewhere", MediaId.Kind.Genre, "7")))
    }

    @Test
    fun pagesAreSlicesThatEndShort() {
        val list = (1..5).toList()
        assertEquals(listOf(1, 2), LocalLibrary.pageOf(list, 0, 2))
        assertEquals(listOf(5), LocalLibrary.pageOf(list, 4, 2))
        assertEquals(emptyList<Int>(), LocalLibrary.pageOf(list, 5, 2))
        assertEquals(emptyList<Int>(), LocalLibrary.pageOf(list, -1, 2))
    }
}
