package io.github.xerootg.gemstone.music

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import io.github.xerootg.gemstone.media.MediaSource
import io.github.xerootg.gemstone.ui.Lettered
import io.github.xerootg.gemstone.ui.Seek
import io.github.xerootg.gemstone.ui.lettered
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A long list read a page at a time: the first page as soon as it is shown, the next whenever
 * [more] is called, as a list does when it nears its end. When the source's content changes
 * the list is read again from the start, as far as it had been read, and swapped in at once,
 * so its length and the place it was scrolled to survive the refresh.
 *
 * Reads happen one after another, each continuing from what the last one left; a restart
 * drops every read still on its way or waiting, so nothing from before the change lands
 * after it.
 */
@Stable
class Pages<T> internal constructor(private val scope: CoroutineScope, private val fetch: suspend (from: Int, count: Int) -> List<T>) {
    /** What has been read so far; null until the first page arrives. */
    var items by mutableStateOf<List<T>?>(null)
        private set

    /** Whether the last page has been read. */
    var done by mutableStateOf(false)
        private set

    // The last read queued, and every read not yet finished, for a restart to drop.
    private var job: Job? = null
    private val reads = ArrayList<Job>()

    // Whether a page asked for by [more] is waiting behind other reads; one is enough.
    private var moreQueued = false

    /**
     * Reads the next page after whatever read is under way. Asked again while one is waiting,
     * it does nothing; asked while a restart is reading, it is kept for after it, since the list
     * may still be near its end once the restart lands and nothing would ask again.
     */
    fun more() {
        if (done || moreQueued) return
        if (items == null) {
            if (job?.isActive != true) restart()
            return
        }
        moreQueued = true
        then {
            moreQueued = false
            items?.takeUnless { done }?.let { grow(it, PAGE) }
        }
    }

    /**
     * Reads on until something filed under [letter] is in, or the list ends, or the seek has
     * read [SEEK_BUDGET] more items, so the index can jump to a letter the pages read so far
     * have not reached. A letter's names need not sit together in the order the list is read
     * (an accented title files under its plain letter but can sort after Z), so nothing short of
     * finding one, or reading to the end, settles that a letter has none. Each read is twice as
     * long as the last, up to [LONGEST]: the far end of a long list is a handful of reads away,
     * not hundreds.
     *
     * Says [Seek.Found] once something filed under it is in, and [Seek.Absent] only when the
     * list was read to its end without one. A seek cut short, by its budget or by a restart that
     * dropped it, says [Seek.NotYet]: the letter may still be ahead, and the next seek takes up
     * where this one stopped.
     */
    suspend fun seek(letter: String, letterOf: (T) -> String): Seek {
        // Once this list's scope has ended nothing more will ever be read.
        if (!scope.isActive) return if (filedUnder(items.orEmpty(), 0, letter, letterOf)) Seek.Found else Seek.Absent
        var settled = false
        val reading = then {
            var count = PAGE
            var read = 0
            // Only what each read brought in is looked through again.
            var checked = 0
            while (true) {
                val have = items ?: break
                if (filedUnder(have, checked, letter, letterOf)) break
                checked = have.size
                if (done) break
                if (read >= SEEK_BUDGET) return@then
                grow(have, count)
                read += count
                count = (count * 2).coerceAtMost(LONGEST)
            }
            settled = true
        }
        reading.join()
        return when {
            filedUnder(items.orEmpty(), 0, letter, letterOf) -> Seek.Found
            settled && done -> Seek.Absent
            else -> Seek.NotYet
        }
    }

    /** Reads on until at least [count] items are in or the list ends, then gives what is in. */
    suspend fun upTo(count: Int): List<T> {
        then {
            while (!done) {
                val have = items ?: break
                if (have.size >= count) break
                grow(have, (count - have.size).coerceIn(PAGE, LONGEST))
            }
        }.join()
        return items.orEmpty()
    }

    internal fun restart() {
        reads.forEach { it.cancel() }
        reads.clear()
        job = null
        moreQueued = false
        val keep = maxOf(PAGE, items?.size ?: 0)
        then {
            // A cancelled read throws on its way back from here, so it never lands.
            val fresh = withContext(Dispatchers.Default) { fetch(0, keep) }
            items = fresh
            done = fresh.size < keep
        }
    }

    // Queues [read] after whatever read is under way.
    private fun then(read: suspend () -> Unit): Job {
        val previous = job
        reads.removeAll { !it.isActive }
        return scope.launch {
            previous?.join()
            read()
        }.also {
            job = it
            reads += it
        }
    }

    private suspend fun grow(have: List<T>, count: Int) {
        val page = withContext(Dispatchers.Default) { fetch(have.size, count) }
        items = have + page
        done = page.size < count
    }

    internal companion object {
        const val PAGE = 200

        /** The longest single read while seeking or reading ahead. */
        const val LONGEST = 3200

        /** The most a single seek reads before it gives up on a letter for now. */
        const val SEEK_BUDGET = 25_600

        /** Whether any of [items] from [from] on is filed under [letter]. */
        fun <T> filedUnder(items: List<T>, from: Int, letter: String, letterOf: (T) -> String): Boolean =
            (from until items.size).any { letterOf(items[it]) == letter }
    }
}

@Composable
fun <T> rememberPages(source: MediaSource, fetch: suspend MediaSource.(from: Int, count: Int) -> List<T>): Pages<T> {
    val revision by source.revision.collectAsState()
    val scope = rememberCoroutineScope()
    val pages = remember(source, scope) { Pages(scope) { from, count -> source.fetch(from, count) } }
    LaunchedEffect(pages, revision) { pages.restart() }
    return pages
}

/** A paged list cut into letter groups off the main thread; null until the first page is in. */
@Composable
fun <T> letteredPages(pages: Pages<T>, name: (T) -> String, key: (T) -> String): Lettered<T>? {
    val items = pages.items
    val done = pages.done
    return produceState<Lettered<T>?>(null, items, done) {
        if (items != null) value = withContext(Dispatchers.Default) { lettered(items, name, done, key) }
    }.value
}
