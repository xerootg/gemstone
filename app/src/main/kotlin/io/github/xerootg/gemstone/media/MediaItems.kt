package io.github.xerootg.gemstone.media

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

private const val EXTRA_DURATION = "zune.durationMs"
private const val EXTRA_ARTWORK = "zune.artwork"
private const val EXTRA_PLACED = "zune.placed"
private const val EXTRA_ARTIST_ID = "zune.artistId"
private const val EXTRA_ALBUM_ID = "zune.albumId"

/**
 * The playable URI travels twice: as the item's own URI and in its request metadata. A
 * controller's items reach the session without their URI, so the session puts it back from
 * the request metadata (see [PlaybackService]).
 *
 * A video's artwork is the video file itself, which only this app's [Artwork] loader knows to
 * read as a thumbnail. The session would read whatever artwork URI it is given to the end for
 * the notification, so a video's travels in the extras instead, out of the session's sight.
 *
 * [placed] marks an item whose start the owner chose (from the start, from a chapter), which the
 * player leaves where it starts. Every other book or episode is taken to where its source says
 * it was left as it arrives, so the marker is the exception and its absence the safe default
 * (see [placed][MediaItem.placed]).
 *
 * A track's linked artist and album travel in the extras too, so now playing can open the artist
 * the source means rather than guessing from a name others may share, and a song kept on the
 * phone from the queue keeps its place under its artist and album.
 */
fun Playable.toMediaItem(placed: Boolean = false): MediaItem {
    val target = Uri.parse(uri)
    val cover = coverPlaceOf(this)
    val metadata = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(subtitle.ifEmpty { null })
        .setAlbumTitle(album)
        .setArtworkUri(cover.shared?.let(Uri::parse))
        .setMediaType(mediaTypeOf(this))
        .setIsBrowsable(false)
        .setIsPlayable(true)
        .setExtras(
            Bundle().apply {
                putLong(EXTRA_DURATION, durationMs)
                cover.kept?.let { putString(EXTRA_ARTWORK, it) }
                artistId?.let { putString(EXTRA_ARTIST_ID, it.encoded) }
                albumId?.let { putString(EXTRA_ALBUM_ID, it.encoded) }
            },
        )
        .build()
    return MediaItem.Builder()
        .setMediaId(id.encoded)
        .setUri(target)
        .setRequestMetadata(
            MediaItem.RequestMetadata.Builder()
                .setMediaUri(target)
                .setExtras(if (placed) Bundle().apply { putBoolean(EXTRA_PLACED, true) } else null)
                .build(),
        )
        .setMediaMetadata(metadata)
        .build()
}

/**
 * Where a queued item's cover travels: [shared] is the artwork the session is given, [kept] the
 * one carried in the extras out of its sight (a video's; see [toMediaItem]). Either way it is the
 * item's own artwork string as it was, read back as [artwork], whatever source it came from.
 */
internal data class CoverPlace(val shared: String?, val kept: String?) {
    val artwork: String? get() = shared ?: kept
}

internal fun coverPlaceOf(item: Playable) = if (item is Video) CoverPlace(null, item.artwork) else CoverPlace(item.artwork, null)

/**
 * The kind of item the session is told about. It also travels with the queued item, so the
 * player can tell spoken word from music and video without asking the source.
 */
private fun mediaTypeOf(item: Playable): Int = when {
    item is Video -> MediaMetadata.MEDIA_TYPE_VIDEO
    item is Episode -> MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE
    item.spoken -> MediaMetadata.MEDIA_TYPE_AUDIO_BOOK
    else -> MediaMetadata.MEDIA_TYPE_MUSIC
}

/** Reads a queued item back for the screens; null for anything this app did not queue. */
fun MediaItem.toPlayable(): Playable? {
    val id = MediaId.decode(mediaId) ?: return null
    return QueuedItem(
        id = id,
        title = mediaMetadata.title?.toString().orEmpty(),
        subtitle = mediaMetadata.artist?.toString().orEmpty(),
        album = mediaMetadata.albumTitle?.toString(),
        artwork = CoverPlace(mediaMetadata.artworkUri?.toString(), mediaMetadata.extras?.getString(EXTRA_ARTWORK)).artwork,
        uri = (localConfiguration?.uri ?: requestMetadata.mediaUri)?.toString().orEmpty(),
        durationMs = mediaMetadata.extras?.getLong(EXTRA_DURATION) ?: 0,
        spoken = PlaybackRules.isSpoken(mediaMetadata.mediaType),
        artistId = mediaMetadata.extras?.getString(EXTRA_ARTIST_ID)?.let(MediaId::decode),
        albumId = mediaMetadata.extras?.getString(EXTRA_ALBUM_ID)?.let(MediaId::decode),
    )
}

/** Whether the owner chose where the item starts; see [toMediaItem]. */
internal val MediaItem.placed: Boolean get() = requestMetadata.extras?.getBoolean(EXTRA_PLACED) == true

/** Gives back the URI a controller's item lost on its way to the session. */
internal fun MediaItem.withPlayableUri(): MediaItem? = when {
    localConfiguration != null -> this
    requestMetadata.mediaUri != null -> buildUpon().setUri(requestMetadata.mediaUri).build()
    else -> null
}

private data class QueuedItem(
    override val id: MediaId,
    override val title: String,
    override val subtitle: String,
    override val album: String?,
    override val artwork: String?,
    override val uri: String,
    override val durationMs: Long,
    override val spoken: Boolean,
    override val artistId: MediaId?,
    override val albumId: MediaId?,
) : Playable
