package io.github.xerootg.zunelauncher.sources.subsonic

import io.github.xerootg.zunelauncher.media.Album
import io.github.xerootg.zunelauncher.media.Artist
import io.github.xerootg.zunelauncher.media.Genre
import io.github.xerootg.zunelauncher.media.LateAddress
import io.github.xerootg.zunelauncher.media.LocalLibrary
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.Track

/**
 * Turns the API's entries into this app's items. Every item gets a [LateAddress] in place of a
 * real address: the stream and cover addresses carry the sign-in, so they are made only when
 * something is loaded.
 */
internal class SubsonicMapping(private val source: String) {
    fun artist(entry: ArtistEntry) = Artist(
        id = id(MediaId.Kind.Artist, entry.id),
        name = LocalLibrary.clean(entry.name) ?: LocalLibrary.UNKNOWN,
        albumCount = entry.albumCount,
        // The artist index does not count songs; nothing on screen needs the number.
        trackCount = 0,
    )

    fun album(entry: AlbumEntry) = Album(
        id = id(MediaId.Kind.Album, entry.id),
        title = LocalLibrary.clean(entry.name) ?: LocalLibrary.clean(entry.title) ?: LocalLibrary.UNKNOWN,
        artist = LocalLibrary.clean(entry.artist) ?: LocalLibrary.UNKNOWN,
        year = entry.year?.takeIf { it > 0 },
        trackCount = entry.songCount,
        artwork = art(entry.coverArt),
    )

    fun track(entry: SongEntry): Track {
        val id = id(MediaId.Kind.Track, entry.id)
        return Track(
            id = id,
            title = LocalLibrary.clean(entry.title) ?: LocalLibrary.UNKNOWN,
            artist = LocalLibrary.clean(entry.artist) ?: LocalLibrary.UNKNOWN,
            artistId = entry.artistId?.let { id(MediaId.Kind.Artist, it) },
            album = LocalLibrary.clean(entry.album) ?: LocalLibrary.UNKNOWN,
            albumId = entry.albumId?.let { id(MediaId.Kind.Album, it) },
            disc = entry.discNumber?.takeIf { it > 0 },
            trackNumber = entry.track?.takeIf { it > 0 },
            durationMs = (entry.duration ?: 0).coerceAtLeast(0) * 1000,
            artwork = art(entry.coverArt),
            uri = LateAddress.media(id),
        )
    }

    /** Genres are named, not numbered, in this API, so the name is the key. */
    fun genre(entry: GenreEntry): Genre? =
        LocalLibrary.clean(entry.value)?.let { Genre(id(MediaId.Kind.Genre, it), it) }

    private fun id(kind: MediaId.Kind, key: String) = MediaId(source, kind, key)

    private fun art(coverArt: String?) = coverArt?.takeIf { it.isNotBlank() }?.let { LateAddress.art(source, it) }

    companion object {
        /** An album's songs in its own order: by disc, then by track, untagged ones last. */
        fun albumOrder(tracks: List<Track>): List<Track> =
            tracks.sortedWith(compareBy({ it.disc ?: Int.MAX_VALUE }, { it.trackNumber ?: Int.MAX_VALUE }))
    }
}
