package io.github.xerootg.zunelauncher.media

import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.CompositeMediaSource
import androidx.media3.exoplayer.source.ConcatenatingMediaSource2
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TimelineWithUpdatedMediaItem
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future

/**
 * Makes the player's media sources. An item queued with a [LateAddress] is read in a way only
 * its source can tell: a server may answer with a plain file or with an adaptive stream, and
 * which one is decided only when the item is about to play, and an item may be kept as several
 * files heard one after another. So such an item first asks its source (off the player's thread,
 * on [worker]) what its stream will be like, then is read that way: as the one kind of stream,
 * or as its files joined into one item that seeks across them all. The addresses themselves are
 * still made late, by [LateStreamResolver], as each part loads. Everything else goes straight to
 * [default]. An item [kept] holds whole on the phone is read as it was kept, without asking.
 */
@OptIn(UnstableApi::class)
internal class LateMediaSourceFactory(
    private val default: MediaSource.Factory,
    private val library: io.github.xerootg.zunelauncher.media.MediaSource,
    private val worker: ExecutorService,
    private val kept: KeptStreams? = null,
) : MediaSource.Factory {
    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider) = apply { default.setDrmSessionManagerProvider(provider) }

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy) = apply { default.setLoadErrorHandlingPolicy(policy) }

    override fun getSupportedTypes(): IntArray = default.supportedTypes

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val local = mediaItem.localConfiguration
        val id = local?.uri?.toString()?.let(LateAddress::mediaOf)
        if (id == null || local.mimeType != null) return default.createMediaSource(mediaItem)
        val ask = { runBlocking { library.stream(id) } }
        val shapeOf = { kept?.shapeToPlay(id, ask) ?: StreamShape.of(ask()) }
        return LateMediaSource(mediaItem, worker, shapeOf) { shape -> childFor(mediaItem, id, shape) }
    }

    // One file is read as it is; several are joined into one item that runs across them, each
    // part named by its own late address and given its length up front, so a position deep in
    // the item can be sought before the files before it are opened.
    private fun childFor(item: MediaItem, id: MediaId, shape: StreamShape): MediaSource {
        if (shape.partsMs.size < 2) return default.createMediaSource(if (shape.type == null) item else item.buildUpon().setMimeType(shape.type).build())
        val joined = ConcatenatingMediaSource2.Builder().setMediaSourceFactory(default).setMediaItem(item)
        shape.partsMs.forEachIndexed { index, ms -> joined.add(MediaItem.fromUri(LateAddress.part(id, index)), ms) }
        return joined.build()
    }
}

/** What a late item's stream is like, as far as choosing how to read it goes: its type, and its parts' lengths. */
data class StreamShape(val type: String?, val partsMs: List<Long>) {
    companion object {
        fun of(stream: Stream?) = StreamShape(stream?.type, stream?.parts?.map { it.durationMs }.orEmpty())
    }
}

/**
 * What the phone holds of late items, for the player: whether an item can be read from the phone
 * without its source, and a look at each stream a source gives, to note how it is made up. Only
 * shapes pass through here, never an address.
 */
interface KeptStreams {
    /**
     * How [id] is to be read: as it is kept, when all of it is on the phone; otherwise as [ask]
     * says. Throws when it must not play at all, as its source has left the library.
     */
    fun shapeToPlay(id: MediaId, ask: () -> Stream?): StreamShape

    /**
     * Notes what [stream], just given for [id], is made up of. Throws an [java.io.IOException]
     * when it is another copy of the item than the one partly on the phone, which is then let go,
     * so the load is tried again from the start.
     */
    fun noteStream(id: MediaId, stream: Stream)
}

/**
 * One late item: asks [shapeOf] what its stream is like, then plays through the source
 * [makeChild] makes for that. The item the player and the session see stays the queued one,
 * which names the item only, never the address it was read from.
 */
@OptIn(UnstableApi::class)
private class LateMediaSource(
    private val item: MediaItem,
    private val worker: ExecutorService,
    private val shapeOf: () -> StreamShape,
    private val makeChild: (StreamShape) -> MediaSource,
) : CompositeMediaSource<Unit>() {
    private var child: MediaSource? = null
    private var asking: Future<*>? = null
    private var error: IOException? = null

    // Counts prepares and releases, on the player's thread. An answer is used only if nothing
    // happened since it was asked for: a source released and prepared again while an ask was
    // under way gets two answers, and only the newer may make the child.
    private var generation = 0

    override fun getMediaItem() = item

    override fun prepareSourceInternal(mediaTransferListener: TransferListener?) {
        super.prepareSourceInternal(mediaTransferListener)
        val asked = ++generation
        val handler: Handler = Util.createHandlerForCurrentLooper()
        asking = worker.submit {
            val shape = try {
                Result.success(shapeOf())
            } catch (e: Throwable) {
                // Anything at all, errors included, or the item would wait for an answer for ever.
                // Only the kind of failure: the player hands errors on to the session.
                Result.failure(IOException("cannot ask what kind of stream this is: ${e.javaClass.simpleName}"))
            }
            handler.post {
                if (generation != asked) return@post
                shape.fold(
                    onSuccess = {
                        val made = makeChild(it)
                        child = made
                        prepareChildSource(Unit, made)
                    },
                    onFailure = { error = it as IOException },
                )
            }
        }
    }

    override fun maybeThrowSourceInfoRefreshError() {
        error?.let { throw it }
        super.maybeThrowSourceInfoRefreshError()
    }

    override fun onChildSourceInfoRefreshed(childSourceId: Unit, mediaSource: MediaSource, newTimeline: Timeline) {
        refreshSourceInfo(TimelineWithUpdatedMediaItem.create(newTimeline, item))
    }

    // Periods are only asked for once a timeline has been given, which only the child gives.
    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod =
        checkNotNull(child).createPeriod(id, allocator, startPositionUs)

    override fun releasePeriod(mediaPeriod: MediaPeriod) {
        checkNotNull(child).releasePeriod(mediaPeriod)
    }

    override fun releaseSourceInternal() {
        generation++
        asking?.cancel(false)
        asking = null
        child = null
        error = null
        super.releaseSourceInternal()
    }
}
