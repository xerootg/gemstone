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

    // Every answer is built once, the first time it is asked for, and then only looked up: a
    // list asks for one artist's albums or one album's songs per row it shows.
    private val albumRows by lazy { rows.groupBy { it.albumId } }
    private val allTracks by lazy { rows.map(::toTrack) }
    private val allArtists by lazy { buildArtists() }
    private val albumById by lazy { albumRows.mapValues { (albumId, tracks) -> toAlbum(albumId, tracks) } }
    private val allAlbums by lazy { albumById.values.sortedBy { sortKey(it.title) } }
    private val allGenres by lazy { buildGenres() }
    private val albumsByArtist by lazy {
        // Each album is described from all of its songs, so an artist's page shows the same
        // album as the album list does.
        rows.groupBy { it.artistId }.mapValues { (_, tracks) ->
            tracks.mapTo(LinkedHashSet()) { it.albumId }.map { albumById.getValue(it) }.sortedBy { sortKey(it.title) }
        }
    }
    private val albumsByGenre by lazy {
        rows.filter { it.genreId != null }.groupBy { it.genreId!! }.mapValues { (_, tracks) ->
            tracks.mapTo(HashSet()) { it.albumId }.map { albumById.getValue(it) }.sortedBy { sortKey(it.title) }
        }
    }
    private val tracksByArtist by lazy { tracksBy { it.artistId } }
    private val tracksByGenre by lazy { tracksBy { it.genreId } }

    // An album plays in its own order, not alphabetically.
    private val tracksByAlbum by lazy {
        albumRows.mapValues { (_, tracks) ->
            tracks.sortedWith(compareBy({ it.track / 1000 }, { it.track % 1000 })).map(::toTrack)
        }
    }

    fun artists(): List<Artist> = allArtists

    /** Every album, or those of an artist, or those holding songs of a genre. */
    fun albums(within: MediaId?): List<Album> {
        if (within == null) return allAlbums
        if (within.source != source) return emptyList()
        val key = within.key.toLongOrNull() ?: return emptyList()
        return when (within.kind) {
            MediaId.Kind.Artist -> albumsByArtist[key].orEmpty()
            MediaId.Kind.Genre -> albumsByGenre[key].orEmpty()
            else -> emptyList()
        }
    }

    fun genres(): List<Genre> = allGenres

    fun tracks(within: MediaId?): List<Track> {
        if (within == null) return allTracks
        if (within.source != source) return emptyList()
        val key = within.key.toLongOrNull() ?: return emptyList()
        val index = when (within.kind) {
            MediaId.Kind.Artist -> tracksByArtist
            MediaId.Kind.Genre -> tracksByGenre
            MediaId.Kind.Album -> tracksByAlbum
            else -> return emptyList()
        }
        return index[key].orEmpty()
    }

    private fun buildArtists(): List<Artist> = rows.groupBy { it.artistId }.map { (artistId, tracks) ->
        Artist(
            id = id(MediaId.Kind.Artist, artistId),
            name = tracks.firstNotNullOfOrNull { clean(it.artist) } ?: UNKNOWN,
            albumCount = tracks.distinctBy { it.albumId }.size,
            trackCount = tracks.size,
        )
    }.sortedBy { sortKey(it.name) }

    private fun toAlbum(albumId: Long, tracks: List<AudioRow>) = Album(
        id = id(MediaId.Kind.Album, albumId),
        title = tracks.firstNotNullOfOrNull { clean(it.album) } ?: UNKNOWN,
        artist = albumArtistOf(tracks),
        year = tracks.maxOf { it.year }.takeIf { it > 0 },
        trackCount = tracks.size,
        artwork = albumArt(albumId),
    )

    private fun buildGenres(): List<Genre> = rows.filter { it.genreId != null && clean(it.genre) != null }
        .distinctBy { it.genreId }
        .map { Genre(id(MediaId.Kind.Genre, it.genreId!!), clean(it.genre)!!) }
        .sortedBy { sortKey(it.name) }

    /** Tracks grouped by [keyOf], sharing the Track objects of the full list, in its order. */
    private fun tracksBy(keyOf: (AudioRow) -> Long?): Map<Long, List<Track>> {
        val grouped = HashMap<Long, MutableList<Track>>()
        rows.forEachIndexed { i, row -> keyOf(row)?.let { grouped.getOrPut(it) { ArrayList() } += allTracks[i] } }
        return grouped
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

        /** [count] items of [list] from place [from]; empty past the end. */
        fun <T> pageOf(list: List<T>, from: Int, count: Int): List<T> {
            if (from < 0 || count <= 0 || from >= list.size) return emptyList()
            return list.subList(from, minOf(list.size, from + count)).toList()
        }
    }
}
