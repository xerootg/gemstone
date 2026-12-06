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
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Turns a queued item's [LateAddress] into the real, signed address inside the player, at the
 * moment it starts loading, and nowhere else: the queue and the media session only ever hold
 * the late address. Runs on the player's loading thread, where waiting is allowed. Each stream a
 * source gives is shown to [kept], which notes how it is made up so a copy on the phone can play
 * later without asking; the address itself goes no further.
 */
@OptIn(UnstableApi::class)
internal class LateStreamResolver(private val libraryOf: () -> MediaSource, private val kept: KeptStreams? = null) : ResolvingDataSource.Resolver {
    // Asked for only as something loads, so the library can be made after this.
    private val library get() = libraryOf()

    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        if (dataSpec.uri.scheme != LateAddress.MEDIA) return dataSpec
        val address = dataSpec.uri.toString()
        val id = LateAddress.mediaOf(address) ?: throw IOException("not a media address")
        // Only the kind of trouble goes into the error: the player hands errors to the session.
        val stream = runBlocking { library.stream(id) } ?: throw unplayable(id)
        kept?.noteStream(id, stream)
        val uri = partUri(stream, LateAddress.partOf(address)) ?: throw IOException("this part of the item is no longer offered")
        return dataSpec.withUri(uri.toUri()).withAdditionalHeaders(stream.headers)
    }

    // A source that passes failed items over has already given its one answer: the player is told
    // in a way its load policy does not retry, so the queue moves on now rather than after several
    // more asks. Any other source's item may come back (a server waking up), so it is retried.
    private fun unplayable(id: MediaId): IOException =
        if (library.passesOver(id)) FileNotFoundException("this item cannot be played now")
        else IOException("this item cannot be played now; its source may be signed out")

    // An item in one file is its own first part.
    private fun partUri(stream: Stream, index: Int): String? =
        if (stream.parts.isEmpty()) stream.uri.takeIf { index == 0 } else stream.parts.getOrNull(index)?.uri

    // What the player reports as the address it loaded: never the query, which carries a
    // server's sign-in. The path has to stay whole, port and all: the player reads a streaming
    // playlist's relative addresses against this one. It goes to no other app; the session
    // passes on only an error's kind and message, and neither names the address.
    override fun resolveReportedUri(uri: Uri): Uri = uri.buildUpon().clearQuery().build()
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
