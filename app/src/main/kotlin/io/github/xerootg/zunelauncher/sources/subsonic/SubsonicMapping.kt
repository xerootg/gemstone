package io.github.xerootg.zunelauncher.sources.subsonic

import io.github.xerootg.zunelauncher.media.Album
import io.github.xerootg.zunelauncher.media.Artist
import io.github.xerootg.zunelauncher.media.ArtistInfo
import io.github.xerootg.zunelauncher.media.Genre
import io.github.xerootg.zunelauncher.media.LateAddress
import io.github.xerootg.zunelauncher.media.LocalLibrary
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.RelatedArtist
import io.github.xerootg.zunelauncher.media.Track
import io.github.xerootg.zunelauncher.sources.plainText
import java.net.URLDecoder
import java.net.URLEncoder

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

    /**
     * What the server knows of the artist [artistId]. Its pictures are named by [InfoPicture],
     * since their addresses may carry a sign-in. An artist like them is in the library when
     * [library], the library's artists by id, has them; their picture is the server's cover for
     * them where it has one, else the picture it found elsewhere.
     */
    fun artistInfo(artistId: String, entry: ArtistInfoEntry, library: Map<String, Artist>): ArtistInfo {
        val own = listOf(entry.smallImageUrl, entry.mediumImageUrl, entry.largeImageUrl).any { !it.isNullOrBlank() }
        return ArtistInfo(
            biography = plainText(entry.biography.orEmpty()),
            pictures = if (own) listOf(LateAddress.art(source, InfoPicture(artistId).key())) else emptyList(),
            related = entry.similarArtist.mapNotNull { similar ->
                val name = LocalLibrary.clean(similar.name) ?: return@mapNotNull null
                val picture = art(similar.coverArt)
                    ?: similar.artistImageUrl?.takeIf { it.isNotBlank() }?.let { LateAddress.art(source, InfoPicture(artistId, name).key()) }
                RelatedArtist(name, picture, similar.id.takeIf { it.isNotBlank() }?.let(library::get))
            },
        )
    }

    private fun id(kind: MediaId.Kind, key: String) = MediaId(source, kind, key)

    private fun art(coverArt: String?) = coverArt?.takeIf { it.isNotBlank() }?.let { LateAddress.art(source, it) }

    companion object {
        // Rough sizes for the small and medium pictures: the API does not say, and servers
        // differ, so these only keep the small ones for small uses and lean to the large one.
        private const val SMALL_PX = 34
        private const val MEDIUM_PX = 64

        /**
         * The address of the smallest of the artist's pictures that is at least [sizePx]
         * across, or the largest there is; null when there is none.
         */
        fun pictureFor(entry: ArtistInfoEntry, sizePx: Int): String? {
            val sizes = listOf(SMALL_PX to entry.smallImageUrl, MEDIUM_PX to entry.mediumImageUrl, Int.MAX_VALUE to entry.largeImageUrl)
                .mapNotNull { (px, url) -> url?.takeIf { it.isNotBlank() }?.let { px to it } }
            return (sizes.firstOrNull { it.first >= sizePx } ?: sizes.lastOrNull())?.second
        }

        /** An album's songs in its own order: by disc, then by track, untagged ones last. */
        fun albumOrder(tracks: List<Track>): List<Track> =
            tracks.sortedWith(compareBy({ it.disc ?: Int.MAX_VALUE }, { it.trackNumber ?: Int.MAX_VALUE }))
    }
}

/**
 * A picture from what the server knows of an artist, as the key of a late artwork address:
 * the artist's own, or with [similar] set, that of the artist like them of that name. The real
 * address is looked up again when the picture loads.
 */
internal data class InfoPicture(val artistId: String, val similar: String? = null) {
    fun key(): String = PREFIX + encode(artistId) + (similar?.let { "/" + encode(it) } ?: "")

    companion object {
        // Starts with a character no server's cover id does, so the two never mix.
        private const val PREFIX = "~artist-info/"

        /** The picture [key] names, or null for a key that is the server's own cover id. */
        fun parse(key: String): InfoPicture? {
            if (!key.startsWith(PREFIX)) return null
            val parts = key.substring(PREFIX.length).split('/')
            if (parts.size > 2) return null
            val artistId = decode(parts[0])?.takeIf { it.isNotEmpty() } ?: return null
            val similar = parts.getOrNull(1)?.let { decode(it) ?: return null }
            return InfoPicture(artistId, similar)
        }

        private fun encode(text: String) = URLEncoder.encode(text, "UTF-8")

        private fun decode(text: String) = try {
            URLDecoder.decode(text, "UTF-8")
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}
