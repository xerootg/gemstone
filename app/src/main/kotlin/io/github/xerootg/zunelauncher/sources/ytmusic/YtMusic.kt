package io.github.xerootg.zunelauncher.sources.ytmusic

import io.github.xerootg.zunelauncher.sources.SwitchedCatalogue
import okhttp3.OkHttpClient

/**
 * The YouTube Music catalogue, the one thing the rest of the app takes from this package: its
 * provider for the marketplace and its source for the player, both reading through [http]. Making
 * it asks nothing of the service; only the screens and the player asking do.
 */
fun ytMusicCatalogue(http: OkHttpClient): SwitchedCatalogue =
    SwitchedCatalogue(YtMusicSource(ExtractorStreams(http)), YtMusicMarket.NAME, YtMusicMarket(YtMusicClient(http)))
