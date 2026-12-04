package io.github.xerootg.zunelauncher.media

/** One MediaStore audio row, as read, before any cleaning. */
data class AudioRow(
    val id: Long,
    val title: String?,
    val fileName: String?,
    val artist: String?,
    val artistId: Long,
    val album: String?,
    val albumId: Long,
    val albumArtist: String?,
    val year: Int,
    /** MediaStore packs the disc into the thousands: 2003 is disc two, track three. */
    val track: Int,
    val durationMs: Long,
    val genreId: Long?,
    val genre: String?,
)

/**
 * Builds artists, albums, genres and tracks out of audio rows. Kept free of Android so the
 * rules (what counts as untagged, how albums get their artist, sort order) can be tested.
 * Deriving everything from one list of tracks also means an album never claims songs the
 * track list does not show.
 */
class LocalLibrary(
    private val source: String,
    rows: List<AudioRow>,
    private val trackUri: (Long) -> String,
    private val albumArt: (Long) -> String,
) {
    private val rows = rows.sortedBy { sortKey(titleOf(it)) }

    fun artists(): List<Artist> = rows.groupBy { it.artistId }.map { (artistId, tracks) ->
        Artist(
            id = id(MediaId.Kind.Artist, artistId),
            name = tracks.firstNotNullOfOrNull { clean(it.artist) } ?: UNKNOWN,
            albumCount = tracks.distinctBy { it.albumId }.size,
            trackCount = tracks.size,
        )
    }.sortedBy { sortKey(it.name) }

    fun albums(artist: MediaId?): List<Album> {
        val byArtist = artist?.let { key(it, MediaId.Kind.Artist) ?: return emptyList() }
        val wanted = if (byArtist == null) null else rows.filter { it.artistId == byArtist }.map { it.albumId }.toSet()
        return rows.groupBy { it.albumId }
            .filterKeys { wanted == null || it in wanted }
            .map { (albumId, tracks) ->
                Album(
                    id = id(MediaId.Kind.Album, albumId),
                    title = tracks.firstNotNullOfOrNull { clean(it.album) } ?: UNKNOWN,
                    artist = albumArtistOf(tracks),
                    year = tracks.maxOf { it.year }.takeIf { it > 0 },
                    trackCount = tracks.size,
                    artwork = albumArt(albumId),
                )
            }.sortedBy { sortKey(it.title) }
    }

    fun genres(): List<Genre> = rows.filter { it.genreId != null && clean(it.genre) != null }
        .distinctBy { it.genreId }
        .map { Genre(id(MediaId.Kind.Genre, it.genreId!!), clean(it.genre)!!) }
        .sortedBy { sortKey(it.name) }

    fun tracks(within: MediaId?): List<Track> {
        if (within == null) return rows.map(::toTrack)
        if (within.source != source) return emptyList()
        val key = within.key.toLongOrNull() ?: return emptyList()
        return when (within.kind) {
            MediaId.Kind.Artist -> rows.filter { it.artistId == key }
            MediaId.Kind.Genre -> rows.filter { it.genreId == key }
            // An album plays in its own order, not alphabetically.
            MediaId.Kind.Album -> rows.filter { it.albumId == key }.sortedWith(compareBy({ it.track / 1000 }, { it.track % 1000 }))
            else -> emptyList()
        }.map(::toTrack)
    }

    private fun toTrack(row: AudioRow): Track {
        val (disc, number) = splitTrack(row.track)
        return Track(
            id = id(MediaId.Kind.Track, row.id),
            title = titleOf(row),
            artist = clean(row.artist) ?: UNKNOWN,
            artistId = id(MediaId.Kind.Artist, row.artistId),
            album = clean(row.album) ?: UNKNOWN,
            albumId = id(MediaId.Kind.Album, row.albumId),
            disc = disc,
            trackNumber = number,
            durationMs = row.durationMs.coerceAtLeast(0),
            artwork = albumArt(row.albumId),
            uri = trackUri(row.id),
        )
    }

    private fun id(kind: MediaId.Kind, key: Long) = MediaId(source, kind, key.toString())

    private fun key(id: MediaId, kind: MediaId.Kind): Long? =
        if (id.source == source && id.kind == kind) id.key.toLongOrNull() else null

    companion object {
        const val UNKNOWN = "unknown"
        const val VARIOUS = "various artists"

        /** MediaStore writes this for a missing tag instead of leaving it empty. */
        private const val MEDIASTORE_UNKNOWN = "<unknown>"

        fun clean(tag: String?): String? = tag?.trim()?.takeIf { it.isNotEmpty() && it != MEDIASTORE_UNKNOWN }

        /** Untagged files still need a name, and the file name is what the owner chose. */
        fun titleOf(row: AudioRow): String =
            clean(row.title) ?: clean(row.fileName)?.substringBeforeLast('.')?.takeIf { it.isNotEmpty() } ?: UNKNOWN

        /** Disc and track from MediaStore's packed number; zero means untagged. */
        fun splitTrack(packed: Int): Pair<Int?, Int?> {
            if (packed <= 0) return null to null
            return (packed / 1000).takeIf { it > 0 } to (packed % 1000).takeIf { it > 0 }
        }

        /** The album artist tag when present; otherwise the one artist, or "various artists". */
        fun albumArtistOf(tracks: List<AudioRow>): String {
            tracks.firstNotNullOfOrNull { clean(it.albumArtist) }?.let { return it }
            val artists = tracks.mapNotNull { clean(it.artist) }.distinct()
            return when (artists.size) {
                0 -> UNKNOWN
                1 -> artists[0]
                else -> VARIOUS
            }
        }

        fun sortKey(name: String) = name.lowercase()
    }
}
