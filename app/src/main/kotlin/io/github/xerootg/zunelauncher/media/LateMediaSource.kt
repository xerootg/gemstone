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
 * which one is decided only when the item is about to play. So such an item first asks its
 * source (off the player's thread, on [worker]) what kind of stream it will be, then is read as
 * that kind; the address itself is still made late, by [LateStreamResolver], as each part loads.
 * Everything else goes straight to [default].
 */
@OptIn(UnstableApi::class)
class LateMediaSourceFactory(
    private val default: MediaSource.Factory,
    private val library: io.github.xerootg.zunelauncher.media.MediaSource,
    private val worker: ExecutorService,
) : MediaSource.Factory {
    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider) = apply { default.setDrmSessionManagerProvider(provider) }

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy) = apply { default.setLoadErrorHandlingPolicy(policy) }

    override fun getSupportedTypes(): IntArray = default.supportedTypes

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val local = mediaItem.localConfiguration
        val id = local?.uri?.toString()?.let(LateAddress::mediaOf)
        if (id == null || local.mimeType != null) return default.createMediaSource(mediaItem)
        return LateMediaSource(mediaItem, worker, { runBlocking { library.stream(id) }?.type }, default::createMediaSource)
    }
}

/**
 * One late item: asks [typeOf] what kind of stream it is, then plays through the source
 * [makeChild] makes for the item with that type. The item the player and the session see stays
 * the queued one, which names the item only, never the address it was read from.
 */
@OptIn(UnstableApi::class)
private class LateMediaSource(
    private val item: MediaItem,
    private val worker: ExecutorService,
    private val typeOf: () -> String?,
    private val makeChild: (MediaItem) -> MediaSource,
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
            val type = try {
                Result.success(typeOf())
            } catch (e: Exception) {
                // Only the kind of failure: the player hands errors on to the session.
                Result.failure(IOException("cannot ask what kind of stream this is: ${e.javaClass.simpleName}"))
            }
            handler.post {
                if (generation != asked) return@post
                type.fold(
                    onSuccess = { mime ->
                        val made = makeChild(if (mime == null) item else item.buildUpon().setMimeType(mime).build())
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
