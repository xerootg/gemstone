package io.github.xerootg.zunelauncher.media

import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.net.toUri
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.ListeningExecutorService
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Turns a queued item's [LateAddress] into the real, signed address inside the player, at the
 * moment it starts loading, and nowhere else: the queue and the media session only ever hold
 * the late address. Runs on the player's loading thread, where waiting is allowed.
 */
@OptIn(UnstableApi::class)
class LateStreamResolver(private val library: MediaSource) : ResolvingDataSource.Resolver {
    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        if (dataSpec.uri.scheme != LateAddress.MEDIA) return dataSpec
        val address = dataSpec.uri.toString()
        val id = LateAddress.mediaOf(address) ?: throw IOException("not a media address")
        // Only the kind of trouble goes into the error: the player hands errors to the session.
        val stream = runBlocking { library.stream(id) } ?: throw IOException("this item cannot be played now; its source may be signed out")
        val uri = partUri(stream, LateAddress.partOf(address)) ?: throw IOException("this part of the item is no longer offered")
        return dataSpec.withUri(uri.toUri()).withAdditionalHeaders(stream.headers)
    }

    // An item in one file is its own first part.
    private fun partUri(stream: Stream, index: Int): String? =
        if (stream.parts.isEmpty()) stream.uri.takeIf { index == 0 } else stream.parts.getOrNull(index)?.uri

    // What the player reports as the address it loaded, in events and errors: only the host and
    // the file's name. Never the query, which carries a server's sign-in, nor the rest of the
    // path, where a private feed may put its token. The name stays as the player reads the
    // file's kind from it.
    override fun resolveReportedUri(uri: Uri): Uri = Uri.Builder().scheme(uri.scheme).authority(uri.host).apply {
        uri.lastPathSegment?.let(::appendPath)
    }.build()
}

/**
 * The session's picture loader, for the notification and the lock screen. Artwork given as a
 * [LateAddress] is loaded through the app's own [Artwork] loader, which asks the source for the
 * signed address and shares its cache; anything else goes to Media3's own loader.
 */
@OptIn(UnstableApi::class)
class LateArtworkLoader(private val fallback: BitmapLoader, private val artwork: Artwork) : BitmapLoader {
    private val worker: ListeningExecutorService = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())

    override fun supportsMimeType(mimeType: String) = fallback.supportsMimeType(mimeType)

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = fallback.decodeBitmap(data)

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        if (uri.scheme != LateAddress.ART) return fallback.loadBitmap(uri)
        return worker.submit<Bitmap> {
            runBlocking { artwork.load(uri.toString(), NOTIFICATION_PX) }?.asAndroidBitmap() ?: throw IOException("no cover")
        }
    }

    /** Stops the worker; the session that used this loader has gone. */
    fun release() = worker.shutdown()

    private companion object {
        const val NOTIFICATION_PX = 512
    }
}
