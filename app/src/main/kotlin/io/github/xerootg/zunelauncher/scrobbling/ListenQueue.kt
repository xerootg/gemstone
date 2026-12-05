package io.github.xerootg.zunelauncher.scrobbling

import io.github.xerootg.zunelauncher.sources.feeds.Blobs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The listens waiting to be sent, oldest first, kept in one file in [blobs] so they outlive the
 * app being stopped or the phone restarting. Every listen goes through here, even one sent at
 * once, so it is on the phone before any attempt to send it.
 *
 * Sending goes in two steps: [out] writes down that the oldest few are going out before they
 * do, and [settle] says what became of them. A batch written down as out and never settled (the
 * process killed while it was on its way, or a failure nobody foresaw) is taken to have arrived
 * and dropped the next time the queue is read or sent from: it may have reached the service, and
 * a listen counted twice stays on the owner's profile while one lost goes unnoticed.
 *
 * At most [cap] are kept, and the oldest goes when a new one comes in full: a phone offline for
 * weeks keeps the latest of what was heard rather than refusing new listens. The file holds the
 * listens exactly as they will be sent, and how many of the oldest are out; nothing else.
 *
 * Read on first use, which must be off the main thread.
 */
class ListenQueue(private val blobs: Blobs, private val cap: Int = CAP) {
    private var held: Held? = null

    private val _count = MutableStateFlow(0)

    /** How many wait, those out included; zero until the file is first read. */
    val count: StateFlow<Int> = _count

    /** Reads the file, if not yet read. */
    @Synchronized
    fun load() {
        settled()
    }

    /**
     * Keeps [listen] if [wanted] still says so when the queue's lock is held, so a [clear] just
     * after that check always comes after the listen and takes it too.
     */
    @Synchronized
    fun add(listen: Listen, wanted: () -> Boolean = { true }) {
        if (!wanted()) return
        // Published only once written: a listen the file could not take (storage full) must not
        // be sent from memory, as nothing on the phone would then say it was ever heard.
        val now = held()
        val all = now.listens + listen
        val over = (all.size - cap).coerceAtLeast(0)
        // What goes over the cap goes from the oldest end, where any that are out sit.
        publish(Held(all.drop(over), (now.out - over).coerceAtLeast(0)))
    }

    /**
     * The oldest [most] waiting, in the order they were heard, written down as out before they
     * are given: if that cannot be written they are not given, so nothing goes out that the
     * phone could send again after a restart.
     */
    @Synchronized
    fun out(most: Int): List<Listen> {
        val now = settled()
        val batch = now.listens.take(most)
        if (batch.isNotEmpty()) publish(now.copy(out = batch.size))
        return batch
    }

    /**
     * Says what became of the listens [out] gave: [gone] when they were taken, or may have been,
     * so they leave the queue; otherwise they stay for later. Some may have left meanwhile, over
     * the cap. Taken out of memory first, so even when the file cannot be written they are not
     * sent again while the launcher runs; the file then still says they were out, which drops
     * them after a restart rather than sending them twice.
     */
    @Synchronized
    fun settle(gone: Boolean) {
        val now = held()
        val after = Held(if (gone) now.listens.drop(now.out) else now.listens)
        held = after
        _count.value = after.listens.size
        write(after)
    }

    @Synchronized
    fun clear() {
        held = Held()
        blobs.write(NAME, null)
        _count.value = 0
    }

    /** The oldest [most] waiting and not out, in the order they were heard, leaving them waiting. */
    @Synchronized
    fun oldest(most: Int): List<Listen> = held().let { it.listens.drop(it.out).take(most) }

    // What is held, with a batch left out by an earlier run (or an earlier failure) dropped.
    private fun settled(): Held {
        if (held().out > 0) settle(gone = true)
        return held()
    }

    private fun held(): Held = held ?: read().also {
        held = it
        _count.value = it.listens.size
    }

    private fun publish(next: Held) {
        write(next)
        held = next
        _count.value = next.listens.size
    }

    private fun read(): Held = try {
        blobs.read(NAME)?.let { json.decodeFromString(Held.serializer(), it) } ?: Held()
    } catch (e: Exception) {
        // A file this version cannot read is no use to anyone; start again rather than fail every time.
        Held()
    }

    private fun write(next: Held) {
        blobs.write(NAME, if (next.listens.isEmpty()) null else json.encodeToString(Held.serializer(), next))
    }

    /** The file: the listens, oldest first, and how many at the front are [out]. */
    @Serializable
    private data class Held(val listens: List<Listen> = emptyList(), val out: Int = 0)

    companion object {
        /**
         * The most kept: some two and a half days of songs heard without a break (weeks of
         * ordinary listening), a few hundred kilobytes on the phone, and no more than the
         * service takes in one request.
         */
        const val CAP = 1000
        private const val NAME = "listens.json"

        // Missing fields are left out of the file rather than written as null.
        private val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
    }
}
