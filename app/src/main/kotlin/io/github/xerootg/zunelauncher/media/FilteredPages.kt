package io.github.xerootg.zunelauncher.media

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A source's paged list with the items that do not [keep] left out, read a page at a time. A
 * server pages by its own count, so a page with some items left out comes back short; taken
 * as it is, that would read as the end of the list. Here the source is read on from where it
 * got to until the page asked for is full or the source has truly run out, and what was kept
 * stays, so asking for an earlier page again costs nothing.
 */
class FilteredPages<T>(
    private val source: suspend (from: Int, count: Int) -> List<T>,
    private val keep: (T) -> Boolean,
    private val pageSize: Int = MergedPages.PAGE,
) {
    private val kept = ArrayList<T>()
    private var asked = 0
    private var ended = false
    private val lock = Mutex()

    /** [count] kept items from place [from]; fewer means the end. */
    suspend fun get(from: Int, count: Int): List<T> = lock.withLock {
        while (kept.size < from + count && !ended) {
            val want = maxOf(pageSize, from + count - kept.size)
            val page = source(asked, want)
            asked += page.size
            page.filterTo(kept, keep)
            // A source that fails answers with an empty page and so counts as finished, as in
            // [MergedPages]; the next change of content starts over.
            if (page.size < want) ended = true
        }
        LocalLibrary.pageOf(kept, from, count)
    }
}
