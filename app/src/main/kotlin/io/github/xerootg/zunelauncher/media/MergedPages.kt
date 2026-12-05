package io.github.xerootg.zunelauncher.media

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Several sources' paged lists, merged into one list in name order and read a page at a time.
 * Each source is asked for its next page only when the merge has used up what it gave, so
 * reading the first page of a merged list costs one page from each source, not their whole
 * libraries. Sources that need asking are asked at once, so a slow server holds the list up
 * by its own time only, and each is asked for as much as the request could need from it, so
 * a long read is a few long pages rather than many short ones. What has been merged is kept,
 * so asking for an earlier page again costs nothing.
 *
 * Each source is expected to answer in name order already. When one does not quite agree with
 * [LocalLibrary.sortKey] (a server that files "The Beatles" under B, say), every item still
 * comes out exactly once; only the interleaving is less tidy.
 */
class MergedPages<T>(
    private val sources: List<suspend (from: Int, count: Int) -> List<T>>,
    private val nameOf: (T) -> String,
    private val pageSize: Int = PAGE,
) {
    private val merged = ArrayList<T>()
    private val waiting = List(sources.size) { ArrayDeque<T>() }
    private val asked = IntArray(sources.size)
    private val ended = BooleanArray(sources.size)
    private val lock = Mutex()

    /** [count] items of the merged list from place [from]; fewer means the end. */
    suspend fun get(from: Int, count: Int): List<T> = lock.withLock {
        while (merged.size < from + count && step(from + count - merged.size)) Unit
        LocalLibrary.pageOf(merged, from, count)
    }

    // Moves the first item by name among the sources' next ones onto the merged list, asking
    // the sources that have run dry for up to [needed] more; false once every source has run out.
    private suspend fun step(needed: Int): Boolean {
        val dry = sources.indices.filter { waiting[it].isEmpty() && !ended[it] }
        if (dry.isNotEmpty()) {
            val want = maxOf(pageSize, needed)
            coroutineScope { dry.map { i -> async { i to sources[i](asked[i], want) } }.awaitAll() }
                .forEach { (i, page) -> take(i, page, want) }
        }
        val next = sources.indices
            .filter { waiting[it].isNotEmpty() }
            .minByOrNull { LocalLibrary.sortKey(nameOf(waiting[it].first())) }
            ?: return false
        merged += waiting[next].removeFirst()
        return true
    }

    // A source that fails answers with an empty page and so counts as finished; its access
    // says why, and the next change of content starts the merge over.
    private fun take(i: Int, page: List<T>, asked: Int) {
        this.asked[i] += page.size
        waiting[i].addAll(page)
        if (page.size < asked) ended[i] = true
    }

    companion object {
        const val PAGE = 100
    }
}
