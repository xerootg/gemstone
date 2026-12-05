package io.github.xerootg.zunelauncher.media

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeout

/**
 * The longest one provider is waited for, whatever its own timeouts: a catalogue that never
 * answers is shown as unreachable rather than holding its part of the page open.
 */
const val MARKET_TIMEOUT_MS = 30_000L

/**
 * Runs one call to a provider so that nothing it does can break the page: an answer that is
 * too slow is [MarketTrouble.Unreachable], and anything it throws is [MarketTrouble.Failed].
 * Being cancelled is still being cancelled, so a page left stops its calls.
 */
suspend fun <T> marketCall(timeoutMs: Long = MARKET_TIMEOUT_MS, block: suspend () -> MarketResult<T>): MarketResult<T> =
    try {
        withTimeout(timeoutMs) { block() }
    } catch (e: TimeoutCancellationException) {
        MarketResult.Refused(MarketTrouble.Unreachable)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        MarketResult.Refused(MarketTrouble.Failed)
    }

/**
 * One provider's part of a shelf as read so far: its items, whether there are more, and the
 * trouble of its last read, if that failed. [loading] is set while a read for it is out. [next]
 * is where its next page starts in the provider's own count.
 */
data class ShelfPart<T>(
    val provider: MarketProvider,
    val items: List<T>,
    val more: Boolean,
    val trouble: MarketTrouble? = null,
    val loading: Boolean = false,
    val next: Int = items.size,
)

/**
 * How a shelf asks one provider for a page: null when the provider has no such shelf at all,
 * so it is left off the page rather than shown as refusing.
 */
typealias ShelfAsk<T> = suspend (MarketProvider, PageAsk) -> MarketResult<MarketPage<T>>?

/**
 * The first page of a shelf from every provider that has it, asked all at once and kept in the
 * providers' order. Providers are never merged or ranked against each other: each is a part of
 * its own, under its own name, and one that fails is a part with its trouble.
 */
suspend fun <T> gather(providers: List<MarketProvider>, page: PageAsk, timeoutMs: Long = MARKET_TIMEOUT_MS, ask: ShelfAsk<T>): List<ShelfPart<T>> =
    coroutineScope {
        providers.map { provider -> async { read(provider, page, timeoutMs, ask) } }.awaitAll().filterNotNull()
    }

private suspend fun <T> read(provider: MarketProvider, page: PageAsk, timeoutMs: Long, ask: ShelfAsk<T>): ShelfPart<T>? {
    var offered = true
    val answer = marketCall(timeoutMs) { ask(provider, page) ?: NotOffered.also { offered = false } }
    if (!offered) return null
    return when (answer) {
        is MarketResult.Found -> ShelfPart(provider, answer.value.items, answer.value.more, next = answer.value.next ?: (page.from + answer.value.items.size))
        is MarketResult.Refused -> ShelfPart(provider, emptyList(), more = false, trouble = answer.trouble)
    }
}

/**
 * A shelf on screen: every provider's part, read on a page at a time and each on its own. [parts]
 * is null until the first read is in. A provider asked for more while a read for it is out is
 * not asked twice; one whose read failed keeps what it had and shows the trouble, and is asked
 * again from where it stopped.
 */
class MarketShelf<T>(
    private val providers: List<MarketProvider>,
    private val count: Int = PageAsk.PAGE,
    private val timeoutMs: Long = MARKET_TIMEOUT_MS,
    private val ask: ShelfAsk<T>,
) {
    private val _parts = MutableStateFlow<List<ShelfPart<T>>?>(null)
    val parts: StateFlow<List<ShelfPart<T>>?> = _parts

    suspend fun load() {
        _parts.value = gather(providers, PageAsk(0, count), timeoutMs, ask)
    }

    /**
     * Reads the shelf again from the start, as far as it had been read, for a catalogue whose
     * copy changed. What is shown stays until the new read is in, so a list keeps its length and
     * its place meanwhile. A page still being read for more is dropped when this lands.
     */
    suspend fun reload() {
        val shown = _parts.value ?: return load()
        val asFar = maxOf(count, shown.maxOfOrNull { it.next } ?: 0)
        _parts.value = gather(providers, PageAsk(0, asFar), timeoutMs, ask)
    }

    /** Reads the next page of [providerId]'s part, or reads it again after a failure. */
    suspend fun more(providerId: String) {
        val part = claim(providerId) ?: return
        val answer = marketCall(timeoutMs) { ask(part.provider, PageAsk(part.next, count)) ?: NotOffered }
        _parts.update { parts ->
            // A part no longer loading was read afresh meanwhile, and this page belongs to the old read.
            parts?.map { if (it.provider.id != providerId || !it.loading) it else grown(it, answer) }
        }
    }

    // Marks the part as loading and gives it back, or null when it is unknown, is loading, or
    // has nothing more to read: no more pages, and no trouble that asking again could mend.
    // [update] may run its lambda again when another claim got in first, so only the run that
    // took decides what was claimed.
    private fun claim(providerId: String): ShelfPart<T>? {
        var claimed: ShelfPart<T>? = null
        _parts.update { parts ->
            claimed = null
            parts?.map {
                if (it.provider.id == providerId && !it.loading && (it.more || it.trouble?.retryable == true)) {
                    claimed = it
                    it.copy(loading = true)
                } else {
                    it
                }
            }
        }
        return claimed
    }

    private fun grown(part: ShelfPart<T>, answer: MarketResult<MarketPage<T>>) = when (answer) {
        is MarketResult.Found -> part.copy(
            items = part.items + answer.value.items,
            more = answer.value.more,
            trouble = null,
            loading = false,
            next = answer.value.next ?: (part.next + answer.value.items.size),
        )
        is MarketResult.Refused -> part.copy(trouble = answer.trouble, loading = false)
    }
}
