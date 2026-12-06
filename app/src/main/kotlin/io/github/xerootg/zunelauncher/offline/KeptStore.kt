package io.github.xerootg.zunelauncher.offline

import io.github.xerootg.zunelauncher.sources.feeds.Blobs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json

/**
 * What is kept on the phone ([KeptBook]), written whole on every change. Read once, on first use,
 * off the main thread; until then it is empty. A file that cannot be read (written by a later
 * version, or cut short) starts the book empty rather than failing: the files it named are found
 * again as unkept and go with the automatic cache.
 */
internal class KeptStore(private val blobs: Blobs) {
    private val lock = Any()
    private var loaded = false
    private val _book = MutableStateFlow(KeptBook())

    /** Everything kept now; follows every change. */
    val book: StateFlow<KeptBook> = _book

    /** Reads the book from storage the first time; asked off the main thread. */
    fun load() = synchronized(lock) {
        if (loaded) return@synchronized
        loaded = true
        _book.value = blobs.read(FILE)?.let {
            try {
                json.decodeFromString(KeptBook.serializer(), it)
            } catch (e: Exception) {
                null
            }
        } ?: KeptBook()
    }

    /** Makes [change] to the book and writes it, returning what the change says; one change at a time. */
    fun <T> change(change: (KeptBook) -> Pair<KeptBook, T>): T = synchronized(lock) {
        load()
        val (next, answer) = change(_book.value)
        if (next != _book.value) {
            blobs.write(FILE, json.encodeToString(KeptBook.serializer(), next))
            _book.value = next
        }
        answer
    }

    companion object {
        /** Everything kept and why, as one file. */
        const val FILE = "kept.json"
        private val json = Json { ignoreUnknownKeys = true }
    }
}
