package io.github.xerootg.zunelauncher.pictures

import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.xerootg.zunelauncher.media.Stream
import io.github.xerootg.zunelauncher.sources.fetch
import io.github.xerootg.zunelauncher.sources.sameServerOnly
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * A picture at its full size, for the viewer once the owner zooms in past what the screen-sized
 * preview can show. One at a time, never cached: it is large, and it is let go as soon as the
 * picture is zoomed out or left. Decoded no larger than [MOST_PIXELS] and [LONGEST_SIDE], so a
 * huge picture comes out reduced rather than taking the app's memory. Any failure is no picture,
 * and the preview simply stays; only its kind is logged, never the address.
 */
class FullPictures(http: OkHttpClient) {
    // A full-size picture is larger than a server call's answer: it gets longer to arrive. The
    // address carries the key in a header, so redirects are followed on the same server only.
    private val http = http.newBuilder().callTimeout(60, TimeUnit.SECONDS).build().sameServerOnly()

    suspend fun load(stream: Stream): ImageBitmap? = try {
        val request = Request.Builder().url(stream.uri).apply { stream.headers.forEach { (k, v) -> header(k, v) } }.build()
        val bytes = http.fetch(request) { reply ->
            val body = reply.body
            when {
                !reply.isSuccessful || body == null -> null
                body.contentLength() > MOST_BYTES -> null
                // An answer of unknown length is read only as far as the limit.
                body.source().request(MOST_BYTES + 1) -> null
                else -> body.source().readByteArray()
            }
        }
        // Decoding a large picture takes a while: off the main thread, once the answer is let go.
        bytes?.let { withContext(Dispatchers.Default) { decode(it) } }
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        // Running out of memory on a very large picture included: the preview stays.
        Log.w(TAG, "cannot load a full-size picture: ${t.javaClass.simpleName}")
        null
    }

    private fun decode(bytes: ByteArray): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply { inSampleSize = reduction(bounds.outWidth, bounds.outHeight) }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
    }

    companion object {
        private const val TAG = "FullPictures"
        private const val MOST_BYTES = 64L shl 20
        const val MOST_PIXELS = 12_600_000L
        const val LONGEST_SIDE = 4096

        /** The smallest power-of-two reduction that brings a [width] by [height] picture within both limits. */
        fun reduction(width: Int, height: Int): Int {
            var sample = 1
            while (width.toLong() * height / (sample.toLong() * sample) > MOST_PIXELS || maxOf(width, height) / sample > LONGEST_SIDE) sample *= 2
            return sample
        }
    }
}
