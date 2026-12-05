package io.github.xerootg.zunelauncher.media

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

private const val EXTRA_DURATION = "zune.durationMs"
private const val EXTRA_ARTWORK = "zune.artwork"

/**
 * The playable URI travels twice: as the item's own URI and in its request metadata. A
 * controller's items reach the session without their URI, so the session puts it back from
 * the request metadata (see [PlaybackService]).
 *
 * A video's artwork is the video file itself, which only this app's [Artwork] loader knows to
 * read as a thumbnail. The session would read whatever artwork URI it is given to the end for
 * the notification, so a video's travels in the extras instead, out of the session's sight.
 */
fun Playable.toMediaItem(): MediaItem {
    val target = Uri.parse(uri)
    val metadata = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(subtitle.ifEmpty { null })
        .setAlbumTitle(album)
        .setArtworkUri(artwork?.takeIf { this !is Video }?.let(Uri::parse))
        .setMediaType(if (this is Video) MediaMetadata.MEDIA_TYPE_VIDEO else MediaMetadata.MEDIA_TYPE_MUSIC)
        .setIsBrowsable(false)
        .setIsPlayable(true)
        .setExtras(
            Bundle().apply {
                putLong(EXTRA_DURATION, durationMs)
                if (this@toMediaItem is Video) putString(EXTRA_ARTWORK, artwork)
            },
        )
        .build()
    return MediaItem.Builder()
        .setMediaId(id.encoded)
        .setUri(target)
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(target).build())
        .setMediaMetadata(metadata)
        .build()
}

/** Reads a queued item back for the screens; null for anything this app did not queue. */
fun MediaItem.toPlayable(): Playable? {
    val id = MediaId.decode(mediaId) ?: return null
    return QueuedItem(
        id = id,
        title = mediaMetadata.title?.toString().orEmpty(),
        subtitle = mediaMetadata.artist?.toString().orEmpty(),
        album = mediaMetadata.albumTitle?.toString(),
        artwork = mediaMetadata.artworkUri?.toString() ?: mediaMetadata.extras?.getString(EXTRA_ARTWORK),
        uri = (localConfiguration?.uri ?: requestMetadata.mediaUri)?.toString().orEmpty(),
        durationMs = mediaMetadata.extras?.getLong(EXTRA_DURATION) ?: 0,
    )
}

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
) : Playable
