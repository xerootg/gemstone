package io.github.xerootg.zunelauncher.scrobbling

import io.github.xerootg.zunelauncher.sources.feeds.Blobs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * The listens waiting to be sent, oldest first, kept in one file in [blobs] so they outlive the
 * app being stopped or the phone restarting. Every listen goes through here, even one sent at
 * once, so it is on the phone before any attempt to send it; it leaves only once the service
 * has said it took it (or, see [ListenSender], when that cannot be known).
 *
 * At most [cap] are kept, and the oldest goes when a new one comes in full: a phone offline for
 * weeks keeps the latest of what was heard rather than refusing new listens. The file holds the
 * listens alone, exactly as they will be sent.
 *
 * Read on first use, which must be off the main thread.
 */
class ListenQueue(private val blobs: Blobs, private val cap: Int = CAP) {
    private var listens: MutableList<Listen>? = null

    private val _count = MutableStateFlow(0)

    /** How many wait; zero until the file is first read. */
    val count: StateFlow<Int> = _count

    /** Reads the file, if not yet read. */
    @Synchronized
    fun load() {
        held()
    }

    @Synchronized
    fun add(listen: Listen) {
        // Published only once written: a listen the file could not take (storage full) must not
        // be sent from memory, as nothing on the phone would then say it was ever heard.
        val all = held().toMutableList()
        all += listen
        while (all.size > cap) all.removeAt(0)
        write(all)
        listens = all
    }

    /** The oldest [most] waiting, in the order they were heard. */
    @Synchronized
    fun oldest(most: Int): List<Listen> = held().take(most)

    /**
     * Takes [sent] out, each once, wherever they now are (the oldest may have been dropped
     * meanwhile). Out of memory first, so even when the file cannot be written they are not sent
     * again while the launcher runs.
     */
    @Synchronized
    fun remove(sent: List<Listen>) {
        val all = held()
        for (listen in sent) all.remove(listen)
        // Counted with memory, so the page's number is right even if the write below fails.
        _count.value = all.size
        write(all)
    }

    @Synchronized
    fun clear() {
        listens = mutableListOf()
        blobs.write(NAME, null)
        _count.value = 0
    }

    private fun held(): MutableList<Listen> = listens ?: read().toMutableList().also {
        listens = it
        _count.value = it.size
    }

    private fun read(): List<Listen> = try {
        blobs.read(NAME)?.let { json.decodeFromString(serializer, it) }.orEmpty()
    } catch (e: Exception) {
        // A file this version cannot read is no use to anyone; start again rather than fail every time.
        emptyList()
    }

    private fun write(all: List<Listen>) {
        blobs.write(NAME, if (all.isEmpty()) null else json.encodeToString(serializer, all))
        _count.value = all.size
    }

    companion object {
        /**
         * The most kept: some two and a half days of songs heard without a break (weeks of
         * ordinary listening), a few hundred kilobytes on the phone, and no more than the
         * service takes in one request.
         */
        const val CAP = 1000
        private const val NAME = "listens.json"
        private val serializer = ListSerializer(Listen.serializer())

        // Missing fields are left out of the file rather than written as null.
        private val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
    }
}
