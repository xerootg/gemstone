package io.github.xerootg.zunelauncher.media

import kotlinx.coroutines.flow.StateFlow

/**
 * What every place music and video can come from provides: local files first, servers later.
 * The player and the screens only ever talk to this, so adding a source touches neither.
 *
 * Calls never throw for ordinary trouble (no permission, server down): they return an empty
 * list. [access] only says whether music and video may be read at all; a server source will
 * need it to grow reasons such as "unreachable" or "not signed in". Artwork and playable URIs are plain strings so this layer stays
 * free of Android types; a `content://` or `https://` string is what the loaders expect.
 */
interface MediaSource {
    /** The source part of every [MediaId] this source hands out. */
    val name: String

    /** Whether music and video can be read right now. */
    val access: StateFlow<SourceAccess>

    /** Goes up whenever the content may have changed, so screens know to ask again. */
    val revision: StateFlow<Int>

    suspend fun artists(): List<Artist>

    /** Every album, or only those by [artist] when given. */
    suspend fun albums(artist: MediaId? = null): List<Album>

    /** Every track, or only those inside [within]: an artist, album or genre id. */
    suspend fun tracks(within: MediaId? = null): List<Track>

    suspend fun genres(): List<Genre>

    suspend fun videos(): List<Video>
}

/**
 * [videoLimited] means video can be read, but only the videos the owner picked: Android 14
 * and later let them hand over a chosen few instead of the whole library.
 */
data class SourceAccess(val audio: Boolean, val video: Boolean, val videoLimited: Boolean = false)

/** Anything the player can play, from any source. */
interface Playable {
    val id: MediaId
    val title: String

    /** The second line wherever the item is shown: the artist for a track. */
    val subtitle: String

    /** The album a track comes from; null for anything that has none. */
    val album: String? get() = null
    val artwork: String?
    val uri: String

    /** Zero when the source does not know. */
    val durationMs: Long
}

data class Artist(val id: MediaId, val name: String, val albumCount: Int, val trackCount: Int)

data class Album(
    val id: MediaId,
    val title: String,
    val artist: String,
    val year: Int?,
    val trackCount: Int,
    val artwork: String?,
)

data class Genre(val id: MediaId, val name: String)

data class Track(
    override val id: MediaId,
    override val title: String,
    val artist: String,
    val artistId: MediaId?,
    override val album: String,
    val albumId: MediaId?,
    /** Disc and position on that disc; null when untagged. */
    val disc: Int?,
    val trackNumber: Int?,
    override val durationMs: Long,
    override val artwork: String?,
    override val uri: String,
) : Playable {
    override val subtitle get() = artist
}

data class Video(
    override val id: MediaId,
    override val title: String,
    override val durationMs: Long,
    override val artwork: String?,
    override val uri: String,
) : Playable {
    override val subtitle get() = ""
}
