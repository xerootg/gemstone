package io.github.xerootg.zunelauncher.sources.subsonic

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The parts of the Subsonic API's JSON answers this app reads; anything else is ignored.
// Field names are the API's own. Every answer is wrapped in "subsonic-response".

@Serializable
internal class Envelope(@SerialName("subsonic-response") val response: Response)

@Serializable
internal class Response(
    val status: String = "",
    val version: String? = null,
    /** OpenSubsonic servers name themselves here, such as "navidrome". */
    val type: String? = null,
    val openSubsonic: Boolean = false,
    val error: ApiError? = null,
    val openSubsonicExtensions: List<Extension>? = null,
    val artists: ArtistIndex? = null,
    val artist: ArtistWithAlbums? = null,
    val album: AlbumWithSongs? = null,
    val albumList2: AlbumList? = null,
    val genres: GenreList? = null,
    val songsByGenre: SongList? = null,
    val searchResult3: SearchResult? = null,
    val song: SongEntry? = null,
    val artistInfo2: ArtistInfoEntry? = null,
    val playlists: PlaylistList? = null,
    val playlist: Playlist? = null,
    val tokenInfo: TokenInfo? = null,
)

@Serializable
internal class ApiError(val code: Int = 0)

@Serializable
internal class Extension(val name: String = "")

@Serializable
internal class ArtistIndex(val index: List<IndexEntry> = emptyList())

@Serializable
internal class IndexEntry(val artist: List<ArtistEntry> = emptyList())

/**
 * An artist in the index, or one like another. [artistImageUrl] is a picture elsewhere; it may
 * carry a sign-in, so it never leaves the source.
 */
@Serializable
internal class ArtistEntry(
    val id: String = "",
    val name: String = "",
    val albumCount: Int = 0,
    val coverArt: String? = null,
    val artistImageUrl: String? = null,
)

/**
 * What the server knows of an artist. The biography may be marked up. The image addresses are
 * one picture in three sizes and may carry a sign-in, so they never leave the source.
 */
@Serializable
internal class ArtistInfoEntry(
    val biography: String? = null,
    val smallImageUrl: String? = null,
    val mediumImageUrl: String? = null,
    val largeImageUrl: String? = null,
    val similarArtist: List<ArtistEntry> = emptyList(),
)

@Serializable
internal class ArtistWithAlbums(val id: String, val name: String = "", val album: List<AlbumEntry> = emptyList())

@Serializable
internal class AlbumEntry(
    val id: String,
    val name: String? = null,
    /** Older answers in album lists use "title" where newer ones use "name". */
    val title: String? = null,
    val artist: String? = null,
    val year: Int? = null,
    val songCount: Int = 0,
    val coverArt: String? = null,
)

@Serializable
internal class AlbumWithSongs(
    val id: String,
    val name: String? = null,
    val artist: String? = null,
    val year: Int? = null,
    val songCount: Int = 0,
    val coverArt: String? = null,
    val song: List<SongEntry> = emptyList(),
)

@Serializable
internal class AlbumList(val album: List<AlbumEntry> = emptyList())

@Serializable
internal class GenreList(val genre: List<GenreEntry> = emptyList())

@Serializable
internal class GenreEntry(val value: String = "")

@Serializable
internal class SongList(val song: List<SongEntry> = emptyList())

/** Search answers; listing every song asks for songs alone, so the other two are empty then. */
@Serializable
internal class SearchResult(
    val song: List<SongEntry> = emptyList(),
    val album: List<AlbumEntry> = emptyList(),
    val artist: List<ArtistEntry> = emptyList(),
)

@Serializable
internal class SongEntry(
    val id: String,
    val title: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val artist: String? = null,
    val artistId: String? = null,
    val track: Int? = null,
    val discNumber: Int? = null,
    /** Seconds. */
    val duration: Long? = null,
    val coverArt: String? = null,
    val isVideo: Boolean = false,
)

@Serializable
internal class PlaylistList(val playlist: List<Playlist> = emptyList())

/** A playlist; [entry] is filled only when one playlist is asked for, in the playlist's own order. */
@Serializable
internal class Playlist(val id: String, val name: String = "", val owner: String? = null, val entry: List<PlaylistSong> = emptyList())

/** Of a playlist's songs only the ids are needed, and a long playlist has thousands of them. */
@Serializable
internal class PlaylistSong(val id: String)

/** Who an API key signs in as. */
@Serializable
internal class TokenInfo(val username: String? = null)
