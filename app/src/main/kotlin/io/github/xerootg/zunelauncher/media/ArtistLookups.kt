package io.github.xerootg.zunelauncher.media

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** One catalogue's answer about an artist: what it knows (null when it does not know them), or why it could not say. */
class CatalogueAnswer(val provider: MarketProvider, val result: MarketResult<MarketArtistDetails?>) {
    /** What it knows, when it answered and knows the artist. */
    val details: MarketArtistDetails? get() = (result as? MarketResult.Found)?.value
}

/**
 * Asks the catalogues about one artist, for the artist page, and keeps their answers in memory
 * for as long as the app runs, so going back to a page, or now playing showing the same artist,
 * asks nothing again. Nothing is written anywhere and nothing is logged. Only answers are kept:
 * a catalogue that could not be reached is asked again next time.
 */
class ArtistLookups(private val keep: Int = KEEP) {
    // Least used dropped first. Guarded by itself.
    private val kept = object : LinkedHashMap<String, MarketArtistDetails?>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MarketArtistDetails?>) = size > keep
    }

    /**
     * Every catalogue of [providers] that can look artists up, asked about [name] side by side,
     * each answer in the providers' order. Those without the capability are never asked, so with
     * none switched on this asks no one and answers with nothing. A name that stands for no one
     * in particular (an untagged artist) is never asked about, and answers as nobody knowing them.
     */
    suspend fun find(providers: List<MarketProvider>, name: String, timeoutMs: Long = MARKET_TIMEOUT_MS): List<CatalogueAnswer> = coroutineScope {
        if (ArtistNames.placeholder(name)) return@coroutineScope emptyList()
        providers.filter { it.artistLookup != null }.map { provider -> async { answerOf(provider, name, timeoutMs) } }.awaitAll()
    }

    private suspend fun answerOf(provider: MarketProvider, name: String, timeoutMs: Long): CatalogueAnswer {
        val key = keyOf(provider, name)
        synchronized(kept) { if (key in kept) return CatalogueAnswer(provider, MarketResult.Found(kept[key])) }
        val result = marketCall(timeoutMs) { provider.artistLookup?.artist(name) ?: NotOffered }
        if (result is MarketResult.Found) synchronized(kept) { kept[key] = result.value }
        return CatalogueAnswer(provider, result)
    }

    private fun keyOf(provider: MarketProvider, name: String) = "${provider.id}\n${ArtistNames.normalise(name)}"

    private companion object {
        const val KEEP = 64
    }
}
