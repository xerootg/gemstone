package io.github.xerootg.gemstone.media

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Log
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import io.github.xerootg.gemstone.sources.fetch
import io.github.xerootg.gemstone.sources.signInStaysHome
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.FileNotFoundException
import java.io.IOException

/**
 * Album art for the screens, decoded off the main thread at about the size it is shown and
 * kept in a small memory cache. Sizes are rounded up to a few steps so the same cover shown at
 * nearly the same size is decoded once, and a larger copy already in memory serves a smaller
 * wish. `content://` artwork is read from the phone; a [LateAddress] is handed to [resolve],
 * which asks its source for the real address, and fetched with [http] into the same cache, as
 * is a picture at a public https address.
 * Everything remembered is dropped whenever [changes] emits, since a rescan or a sign-in can
 * add, replace or remove covers; only the covers named when [replaced] emits are dropped, for a
 * source that knows exactly which pictures changed.
 *
 * Each fetched cover is also kept in [files], and a cover kept there is shown from there at once,
 * so lists keep their covers without a network and never wait on a server that is out of reach;
 * the server is asked for it afterwards, once per cover until everything is dropped, and a cover
 * that changed there replaces the one shown, as does one its source says was [replaced], which
 * is asked for again. [reconnected] has the covers that could not be fetched tried again once
 * the network is back.
 */
class Artwork(
    private val context: Context,
    changes: Flow<Unit>,
    replaced: Flow<Set<String>>,
    private val resolve: suspend (artwork: String, sizePx: Int) -> Stream?,
    http: OkHttpClient,
    private val files: CoverFiles? = null,
) {
    // Covers wait their turn in a queue of their own: a fling asks for hundreds, and in the
    // shared client's queue they would hold up the next page of the list behind them. The
    // connections and timeouts are still the shared client's.
    // A cover follows a redirect anywhere, but a sign-in in its headers goes along only on its
    // own server, so another host never sees it.
    private val http = http.newBuilder().dispatcher(Dispatcher()).build().signInStaysHome()

    private val resolver = context.contentResolver
    // A few decodes at a time: a fling through a long list asks for covers faster than they
    // decode, and the whole IO pool working on rows already gone would starve the rows in view.
    // A server cover waiting on the network holds no place here; the HTTP client's own limit
    // of a few requests to one server bounds those.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(DECODES))

    private val cache = object : LruCache<String, ImageBitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    // Most albums have no art; remembering that saves asking the provider again on every scroll.
    // Keyed by artwork alone: a cover missing at one size is missing at all of them.
    private val missing = LruCache<String, Boolean>(MISSING_ENTRIES)

    // A list asks for the same cover from many rows at once; decode it once and share it. Keyed
    // with the generation too, so a load after a rescan never joins a decode from before it.
    // This lock also guards the caches against a rescan clearing them mid-write.
    private val inFlight = HashMap<String, Deferred<ImageBitmap?>>()

    private val _generation = MutableStateFlow(0)

    /** Goes up each time everything remembered is dropped, so shown covers know to load again. */
    val generation: StateFlow<Int> = _generation

    // Covers whose fetch failed since the network was last back, to try again then; guarded by [inFlight].
    private val failed = HashSet<String>()

    // Kept covers, by size step and artwork, the server was asked for since everything was last
    // dropped, or is being asked for now; a cover shown from what is kept is asked for once.
    // Guarded by [inFlight], as is the one below.
    private val asked = HashSet<String>()

    // When a server last failed to give a cover asked for in the background, by host: for a short
    // while the others it holds are not asked for, so a server out of reach is not sent a request
    // per cover in view, each waiting out its timeout. They are asked again once the network is back.
    private val hostFailedAt = HashMap<String, Long>()

    // The background asks, called off when everything is dropped.
    private val asking = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val askingTurns = Semaphore(ASKING)

    private val _versions = MutableStateFlow<Map<String, Int>>(emptyMap())

    /** How many times each cover was dropped on its own since everything last was, so a shown one knows to load again. */
    val versions: StateFlow<Map<String, Int>> = _versions

    init {
        scope.launch { changes.collect { clear() } }
        scope.launch {
            replaced.collect {
                // Their kept copies are old: shown until the new ones come, which are asked for again.
                synchronized(inFlight) { asked.removeAll { key -> key.substringAfter('|') in it } }
                forget(it)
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
        val step = step(sizePx)
        val key = key(artwork, step)
        val job = synchronized(inFlight) {
            val generation = _generation.value
            val version = _versions.value[artwork] ?: 0
            val decodeKey = "$generation|$version|$key"
            inFlight.getOrPut(decodeKey) {
                // Started only once it is in the map, so it cannot finish and remove itself first.
                scope.async(start = CoroutineStart.LAZY) {
                    try {
                        val bitmap = try {
                            val picture = if (LateAddress.isLate(artwork) || isOpenPicture(artwork)) fetch(artwork, step) else decode(artwork.toUri(), step)
                            picture?.asImageBitmap()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (t: Throwable) {
                            // Rethrown, this would reach the screen awaiting the cover and crash the
                            // app (running out of memory on a huge picture, say). Show nothing, and
                            // do not remember it as missing: the next try may succeed.
                            // Only the kind of failure: a cover's address can say what was browsed or played.
                            Log.w(TAG, "cannot load a cover: ${t.javaClass.simpleName}")
                            synchronized(inFlight) { failed += artwork }
                            return@async null
                        }
                        synchronized(inFlight) {
                            // A rescan while decoding may have replaced this cover: keep it out of the cache.
                            if (_generation.value == generation && (_versions.value[artwork] ?: 0) == version) {
                                if (bitmap != null) cache.put(key, bitmap) else missing.put(artwork, true)
                            }
                        }
                        bitmap
                    } finally {
                        synchronized(inFlight) { inFlight.remove(decodeKey) }
                    }
                }
            }
        }
        job.start()
        return try {
            job.await()
        } catch (e: CancellationException) {
            // The shared load was called off by everything being dropped, not this caller: show
            // nothing now; the generation going up has the screens ask again.
            currentCoroutineContext().ensureActive()
            null
        }
    }

    /** Tries again the covers that failed to load, for when the network is back: the screens showing them load them anew. */
    fun reconnected() {
        val again = synchronized(inFlight) {
            hostFailedAt.clear()
            failed.toSet().also { failed.clear() }
        }
        if (again.isNotEmpty()) forget(again)
    }

    private fun clear() {
        synchronized(inFlight) {
            cache.evictAll()
            missing.evictAll()
            // No later load can join these once the generation goes up, so call them off, and a
            // cover being fetched from a source that just left stops being read from it.
            inFlight.values.forEach { it.cancel() }
            inFlight.clear()
            asking.coroutineContext.cancelChildren()
            asked.clear()
            hostFailedAt.clear()
            _versions.value = emptyMap()
            _generation.value += 1
        }
    }

    // Drops [artworks] at every size, and whether they were missing; a decode of one already
    // under way finds its version changed and keeps out of the cache.
    private fun forget(artworks: Set<String>) {
        synchronized(inFlight) {
            for (artwork in artworks) {
                var step = step(0)
                while (true) {
                    cache.remove(key(artwork, step))
                    if (step >= MAX_STEP) break
                    step *= 2
                }
                missing.remove(artwork)
            }
            _versions.value = _versions.value.toMutableMap().apply { for (artwork in artworks) this[artwork] = (this[artwork] ?: 0) + 1 }
        }
    }

    /**
     * A server's cover, fetched off the main thread and decoded at about [size]. Null, and
     * remembered as missing, when the source has none to give; an answer that is not a picture
     * counts as none, since this API answers a missing cover with an error message. A network
     * failure throws, so the cover is tried again next time rather than remembered as missing.
     * What is thrown names the failure only: the address it went to carries a sign-in. A copy
     * kept on the phone is decoded instead, at once, and the server asked afterwards.
     */
    private suspend fun fetch(artwork: String, size: Int): Bitmap? {
        val kept = files?.read(artwork, size)
        if (kept != null) {
            askLater(artwork, size, kept)
            return decodeBytes(kept, size)
        }
        val bytes = fetchBytes(artwork, size)?.also { files?.write(artwork, size, it) } ?: return null
        return decodeBytes(bytes, size)
    }

    // Asks the server, in the background, for a cover shown from the copy [kept]: one that differs
    // is kept and replaces the one shown. Once per cover and size until everything is dropped; a
    // couple at a time, so a server found out of reach is not then sent the rest.
    private fun askLater(artwork: String, size: Int, kept: ByteArray) {
        val key = key(artwork, size)
        if (!synchronized(inFlight) { asked.add(key) }) return
        asking.launch {
            askingTurns.withPermit {
                var host: String? = null
                try {
                    val stream = streamOf(artwork, size) ?: return@withPermit
                    host = stream.uri.toHttpUrlOrNull()?.host
                    val resting = synchronized(inFlight) { host?.let { hostFailedAt[it] }?.let { now() - it < HOST_REST_MS } == true }
                    if (resting) throw IOException("its server failed moments ago")
                    val bytes = fetchFrom(stream)
                    // None there now: the kept copy goes on standing in rather than leave a blank.
                    if (bytes != null && !bytes.contentEquals(kept)) {
                        files?.write(artwork, size, bytes)
                        forget(setOf(artwork))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    synchronized(inFlight) {
                        asked -= key
                        failed += artwork
                        // Only a fresh failure starts the rest; one skipped for it does not lengthen it.
                        if (host != null && hostFailedAt[host]?.let { now() - it < HOST_REST_MS } != true) hostFailedAt[host] = now()
                    }
                }
            }
        }
    }

    private fun decodeBytes(bytes: ByteArray, size: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, size) }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    // The cover's bytes from its server, or null when it has none; a network failure throws.
    private suspend fun fetchBytes(artwork: String, size: Int): ByteArray? = streamOf(artwork, size)?.let { fetchFrom(it) }

    // Where the cover is fetched from, or null when its source has none to give.
    private suspend fun streamOf(artwork: String, size: Int): Stream? = if (isOpenPicture(artwork)) Stream(artwork) else resolve(artwork, size)

    private suspend fun fetchFrom(stream: Stream): ByteArray? {
        val request = Request.Builder().url(stream.uri).apply { stream.headers.forEach { (k, v) -> header(k, v) } }.build()
        return try {
            http.fetch(request) { reply ->
                val body = reply.body
                when {
                    reply.code == 404 -> null
                    !reply.isSuccessful -> throw IOException("cover answered ${reply.code}")
                    body == null -> null
                    // No type said is tried as a picture; the decode below tells.
                    body.contentType()?.let { it.type != "image" } == true -> null
                    body.contentLength() > MAX_COVER_BYTES -> null
                    // An answer of unknown length is read only as far as the limit.
                    body.source().request(MAX_COVER_BYTES + 1) -> null
                    else -> body.source().readByteArray()
                }
            }
        } catch (e: IOException) {
            throw IOException("cover fetch failed: ${e.javaClass.simpleName}")
        }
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
            decodeSampled(uri, size) ?: videoFrame(uri, size)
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

    // A video's artwork is the video itself, which is no picture to decode: take a frame from it,
    // reduced so its shorter side is about [size] whichever way the video is turned.
    private fun videoFrame(uri: Uri, size: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: return null
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: return null
            val box = frameBox(width, height, size)
            if (box <= 0) return null
            return retriever.getScaledFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, box, box)
        } finally {
            retriever.release()
        }
    }

    private fun key(artwork: String, step: Int) = "$step|$artwork"

    private fun now() = System.nanoTime() / 1_000_000

    // A picture at a public https address, such as an app's icon in a catalogue: it carries no
    // sign-in, so it is fetched as it is rather than asked of a source.
    private fun isOpenPicture(artwork: String) = artwork.startsWith("https://")

    companion object {
        private const val TAG = "Artwork"
        private const val MISSING_ENTRIES = 512
        private const val DECODES = 4
        private const val ASKING = 2
        private const val HOST_REST_MS = 60_000L
        private const val MAX_STEP = 1024
        private const val MAX_COVER_BYTES = 16L shl 20
        private val CACHE_BYTES = (Runtime.getRuntime().maxMemory() / 16).coerceAtMost(48L shl 20).toInt()

        /** The decode size for a wanted size: the next power of two from 64 up to 1024. */
        fun step(sizePx: Int): Int {
            var step = 64
            while (step < sizePx && step < MAX_STEP) step *= 2
            return step
        }

        /**
         * The side of the square a video frame is fitted into so that its shorter side comes
         * out at [size], or smaller for a video smaller than that. Zero for an unknown size.
         */
        fun frameBox(width: Int, height: Int, size: Int): Int {
            if (width <= 0 || height <= 0) return 0
            val short = minOf(width, height)
            val long = maxOf(width, height)
            return if (short <= size) long else (size.toLong() * long / short).toInt()
        }

        /** The largest power-of-two reduction that keeps the shorter side at least [size]. */
        fun sampleSize(width: Int, height: Int, size: Int): Int {
            var sample = 1
            while (minOf(width, height) / (sample * 2) >= size) sample *= 2
            return sample
        }
    }
}
