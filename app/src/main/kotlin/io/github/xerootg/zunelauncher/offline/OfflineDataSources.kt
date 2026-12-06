package io.github.xerootg.zunelauncher.offline

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheKeyFactory
import io.github.xerootg.zunelauncher.media.MediaId
import java.io.FileNotFoundException

/** Every cached load is filed under its item's own key, never under the address it was read from. */
@OptIn(UnstableApi::class)
internal val ItemKeys = CacheKeyFactory { spec -> OfflineRules.keyFor(spec.uri.toString()) ?: spec.key ?: spec.uri.toString() }

/**
 * Sends each load either through the cache ([cached]), for the late address of an audio item, or
 * straight on ([direct]) for anything else: the phone's own files, videos, artwork. Which one is
 * chosen as each load opens, from its address alone (see [OfflineRules.routeOf]). An audio item
 * whose source is not in the library ([sourceThere]) does not load at all, even when all of it is
 * on the phone: its source is switched off, and the store does not stand in for it.
 */
@OptIn(UnstableApi::class)
internal class RoutingDataSourceFactory(
    private val cached: DataSource.Factory,
    private val direct: DataSource.Factory,
    private val sourceThere: (MediaId) -> Boolean,
) : DataSource.Factory {
    override fun createDataSource(): DataSource = Routing(cached.createDataSource(), direct.createDataSource(), sourceThere)

    private class Routing(private val cached: DataSource, private val direct: DataSource, private val sourceThere: (MediaId) -> Boolean) : DataSource {
        private var open: DataSource? = null

        override fun addTransferListener(transferListener: TransferListener) {
            cached.addTransferListener(transferListener)
            direct.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val chosen = when (OfflineRules.routeOf(dataSpec.uri.toString(), sourceThere)) {
                OfflineRules.Route.Cache -> cached
                OfflineRules.Route.Direct -> direct
                // Not retried by the player: the source stays off until the owner turns it on.
                OfflineRules.Route.Refuse -> throw FileNotFoundException("its source is switched off")
            }
            open = chosen
            return chosen.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = checkNotNull(open).read(buffer, offset, length)

        override fun getUri(): Uri? = open?.uri

        override fun getResponseHeaders(): Map<String, List<String>> = open?.responseHeaders.orEmpty()

        override fun close() {
            try {
                open?.close()
            } finally {
                open = null
            }
        }
    }
}

/**
 * Wraps the source the cache reads from the network through, so that it reports the late address
 * it was asked for as where it read from. The cache writes down where a load really came from
 * when that differs, and the real address of a stream (a private feed's file, say) can carry a
 * sign-in in its path; this way the cache's index only ever holds the item's own name.
 */
@OptIn(UnstableApi::class)
internal class NamelessDataSourceFactory(private val upstream: DataSource.Factory) : DataSource.Factory {
    override fun createDataSource(): DataSource = Nameless(upstream.createDataSource())

    private class Nameless(private val inner: DataSource) : DataSource {
        private var asked: Uri? = null

        override fun addTransferListener(transferListener: TransferListener) = inner.addTransferListener(transferListener)

        override fun open(dataSpec: DataSpec): Long {
            asked = dataSpec.uri
            return inner.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = inner.read(buffer, offset, length)

        override fun getUri(): Uri? = asked

        // The answer's headers are not passed on: nothing the cache keeps needs them.
        override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()

        override fun close() {
            asked = null
            inner.close()
        }
    }
}
