package io.github.xerootg.zunelauncher.media

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.Log
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.net.toUri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.io.FileNotFoundException

/**
 * Album art for the screens, decoded off the main thread at about the size it is shown and
 * kept in a small memory cache. Sizes are rounded up to a few steps so the same cover shown at
 * nearly the same size is decoded once, and a larger copy already in memory serves a smaller
 * wish. Only `content://` artwork is read for now; a server source will bring its own fetching.
 * Everything remembered is dropped whenever [changes] moves, since a rescan can add, replace
 * or remove covers.
 */
class Artwork(context: Context, changes: StateFlow<Int>) {
    private val resolver = context.contentResolver
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val cache = object : LruCache<String, ImageBitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    // Most albums have no art; remembering that saves asking the provider again on every scroll.
    // Keyed by artwork alone: a cover missing at one size is missing at all of them.
    private val missing = LruCache<String, Boolean>(MISSING_ENTRIES)

    // A list asks for the same cover from many rows at once; decode it once and share it.
    private val inFlight = HashMap<String, Deferred<ImageBitmap?>>()

    private val _generation = MutableStateFlow(0)

    /** Goes up each time everything remembered is dropped, so shown covers know to load again. */
    val generation: StateFlow<Int> = _generation

    init {
        scope.launch {
            changes.drop(1).collect {
                clear()
                _generation.value += 1
            }
        }
    }

    fun cached(artwork: String, sizePx: Int): ImageBitmap? {
        var step = step(sizePx)
        while (true) {
            cache.get(key(artwork, step))?.let { return it }
            if (step >= MAX_STEP) return null
            step *= 2
        }
    }

    suspend fun load(artwork: String, sizePx: Int): ImageBitmap? {
        cached(artwork, sizePx)?.let { return it }
        if (missing.get(artwork) != null) return null
        val key = key(artwork, step(sizePx))
        val job = synchronized(inFlight) {
            inFlight.getOrPut(key) {
                // Started only once it is in the map, so it cannot finish and remove itself first.
                scope.async(start = CoroutineStart.LAZY) {
                    try {
                        val bitmap = decode(artwork.toUri(), step(sizePx))?.asImageBitmap()
                        if (bitmap != null) cache.put(key, bitmap) else missing.put(artwork, true)
                        bitmap
                    } finally {
                        synchronized(inFlight) { inFlight.remove(key) }
                    }
                }
            }
        }
        job.start()
        return job.await()
    }

    private fun clear() {
        cache.evictAll()
        missing.evictAll()
    }

    private fun decode(uri: Uri, size: Int): Bitmap? {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                return resolver.loadThumbnail(uri, Size(size, size), null)
            } catch (e: FileNotFoundException) {
                return null // no art for this album: the ordinary case
            } catch (e: Exception) {
                // Some providers serve the file but not a thumbnail of it; decode it directly.
                Log.w(TAG, "no thumbnail for $uri", e)
            }
        }
        return try {
            decodeSampled(uri, size)
        } catch (e: FileNotFoundException) {
            null
        } catch (e: Exception) {
            Log.w(TAG, "cannot load $uri", e)
            null
        }
    }

    // Before Android 10 there is no thumbnail call: read the bounds, then decode a reduced copy.
    private fun decodeSampled(uri: Uri, size: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openFileDescriptor(uri, "r")?.use { BitmapFactory.decodeFileDescriptor(it.fileDescriptor, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, size) }
        return resolver.openFileDescriptor(uri, "r")?.use { BitmapFactory.decodeFileDescriptor(it.fileDescriptor, null, options) }
    }

    private fun key(artwork: String, step: Int) = "$step|$artwork"

    companion object {
        private const val TAG = "Artwork"
        private const val MISSING_ENTRIES = 512
        private const val MAX_STEP = 1024
        private val CACHE_BYTES = (Runtime.getRuntime().maxMemory() / 16).coerceAtMost(48L shl 20).toInt()

        /** The decode size for a wanted size: the next power of two from 64 up to 1024. */
        fun step(sizePx: Int): Int {
            var step = 64
            while (step < sizePx && step < MAX_STEP) step *= 2
            return step
        }

        /** The largest power-of-two reduction that keeps the shorter side at least [size]. */
        fun sampleSize(width: Int, height: Int, size: Int): Int {
            var sample = 1
            while (minOf(width, height) / (sample * 2) >= size) sample *= 2
            return sample
        }
    }
}
