package io.github.xerootg.zunelauncher.sources.ytmusic

import io.github.xerootg.zunelauncher.sources.SwitchedCatalogue
import okhttp3.OkHttpClient
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The YouTube Music catalogue, the one thing the rest of the app takes from this package: its
 * provider for the marketplace and its source for the player, both reading through [http]. Making
 * it asks nothing of the service; only the screens and the player asking do.
 */
fun ytMusicCatalogue(http: OkHttpClient): SwitchedCatalogue {
    val off = AtomicBoolean(false)
    return switchedCatalogue(off, YtMusicSource(ExtractorStreams(http, off)), YtMusicClient(http, off = off))
}

/**
 * The catalogue around its parts, all sharing [off]: closing it sets that, so the client and the
 * extractor refuse every request from then on, even one an ask already under way was about to
 * make, and stops the source's lookups.
 */
internal fun switchedCatalogue(off: AtomicBoolean, source: YtMusicSource, client: YtMusicClient) =
    SwitchedCatalogue(source, YtMusicMarket.NAME, YtMusicMarket(client)) {
        off.set(true)
        source.close()
    }
