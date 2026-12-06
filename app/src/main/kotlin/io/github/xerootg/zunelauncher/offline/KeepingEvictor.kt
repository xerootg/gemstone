package io.github.xerootg.zunelauncher.offline

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import java.util.TreeSet

/**
 * Holds what is played to [limitBytes], dropping the least recently used first, and never drops
 * anything [kept] names: kept items and the automatic cache share one store, so an item played
 * to its end and then kept is already on the phone, but only what is not kept counts toward the
 * limit. Called by the cache under its own lock, as Media3's own evictors are.
 */
@OptIn(UnstableApi::class)
internal class KeepingEvictor(limitBytes: Long, private val kept: (String) -> Boolean) : CacheEvictor {
    @Volatile
    var limitBytes: Long = limitBytes

    /**
     * Nothing is dropped until what is kept has been read: the store opens before that, and until
     * then every kept item would look like one only played.
     */
    @Volatile
    var holding = true

    // Oldest used first; ties broken by key and place, so two spans are never taken for one.
    private val spans = TreeSet<CacheSpan>(compareBy<CacheSpan> { it.lastTouchTimestamp }.then { a, b -> a.compareTo(b) })

    // Everything in the store, kept or not: while that fits, so does what is not kept.
    private var total = 0L

    override fun requiresCacheSpanTouches() = true

    override fun onCacheInitialized() {}

    // A kept item's file counts toward nothing, so nothing played is dropped to make room for it.
    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length != C.LENGTH_UNSET.toLong() && !kept(key)) trim(cache, length)
    }

    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        if (spans.add(span)) total += span.length
        trim(cache, 0)
    }

    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        if (spans.remove(span)) total -= span.length
    }

    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        onSpanRemoved(cache, oldSpan)
        onSpanAdded(cache, newSpan)
    }

    /**
     * Drops what no longer fits, with room for [incoming] bytes more. The caller holds the cache's
     * lock: the cache does when it calls in, and [Offline] takes it for a new limit or a change in
     * what is kept.
     */
    fun trim(cache: Cache, incoming: Long) {
        if (holding || total + incoming <= limitBytes) return
        val drop = OfflineRules.toEvict(spans.toList(), { it.key }, { it.length }, kept, limitBytes, incoming)
        for (span in drop) cache.removeSpan(span)
    }
}
