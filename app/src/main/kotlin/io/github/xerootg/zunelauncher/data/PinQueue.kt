package io.github.xerootg.zunelauncher.data

import io.github.xerootg.zunelauncher.sources.feeds.Blobs
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicReference
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * The apps whose shortcut pins the system has not been told yet, kept in [blobs] so they
 * outlive the process: an import's pins wait for the launcher to become the home app, which may
 * be several starts later. Holds app keys only, nothing secret.
 *
 * [ready] says whether the system can be told now; [pin] tells it for one app, and says false
 * when the system could not take it at that moment (a work profile paused or locked) but may later.
 * Apps are kept, and their write asked for, before they are told, and leave the queue only once
 * [pin] says they are done, so one cut short by the process ending, or put off by the system, is
 * told at a later [flush] or start.
 *
 * Writing goes to [writes], one at a time, so a launcher start never waits on the disk. A write
 * takes the newest set, and none is made while that is what is stored already: an app kept and
 * told at once usually never reaches the disk. A batch of apps costs one write when kept and one
 * when told, however many there are.
 *
 * The set in memory is the truth for this process: storage that cannot be read starts it empty,
 * and one that cannot be written only loses the wait across a restart. [warn] hears either, by
 * kind only, on whichever thread it happened. Main thread only, but for the writes.
 */
class PinQueue(
    private val blobs: Blobs,
    private val ready: () -> Boolean,
    private val pin: (String) -> Boolean,
    private val writes: Executor = Executor(Runnable::run),
    private val warn: (String) -> Unit = {},
) {
    private val waiting: MutableSet<String>

    // What the file holds, or null when that is not known; touched by the writes alone, under the lock.
    private var stored: Set<String>?

    // The set the next write takes, or null when no write is waiting.
    private val newest = AtomicReference<Set<String>?>(null)

    init {
        val read = read()
        waiting = read.orEmpty().toMutableSet()
        stored = read
    }

    /** Tells the system about [appKey]'s pins now, or keeps it waiting until it can be told. */
    fun keep(appKey: String) {
        if (waiting.add(appKey)) save()
        if (ready()) tell(listOf(appKey))
    }

    /** Keeps every app in [appKeys] waiting, to be told by the next [flush] that can. */
    fun addAll(appKeys: Collection<String>) {
        if (waiting.addAll(appKeys)) save()
    }

    /**
     * Keeps every app in [appKeys] waiting like [addAll], but on disk before it returns, for a
     * caller about to let go of the only other record of them (an import being dropped).
     */
    fun addAllNow(appKeys: Collection<String>) {
        // Written even when none is new: one already waiting may not have reached the disk yet.
        waiting.addAll(appKeys)
        newest.set(waiting.toSet())
        write()
    }

    /** Tells the system about every app waiting, if it can be told now. */
    fun flush() {
        if (waiting.isNotEmpty() && ready()) tell(waiting.toList())
    }

    private fun tell(appKeys: List<String>) {
        val done = appKeys.filter(pin)
        if (waiting.removeAll(done.toSet())) save()
    }

    // A queue that cannot be read is started afresh: it only ever repeats what the pins on home say.
    private fun read(): Set<String>? = runCatching { blobs.read(NAME)?.let { Json.decodeFromString(keys, it).toSet() } ?: emptySet() }
        .onFailure { warn("the pins waiting could not be read: ${it.javaClass.simpleName}") }
        .getOrNull()

    // One write is asked for while none waits; a later change only swaps the set it will take.
    private fun save() {
        if (newest.getAndSet(waiting.toSet()) == null) writes.execute(::write)
    }

    // Locked, as a write made now may meet one running on [writes].
    @Synchronized
    private fun write() {
        val set = newest.getAndSet(null) ?: return
        if (set == stored) return
        runCatching { blobs.write(NAME, if (set.isEmpty()) null else Json.encodeToString(keys, set.sorted())) }
            .onSuccess { stored = set }
            .onFailure { warn("the pins waiting could not be kept: ${it.javaClass.simpleName}") }
    }

    companion object {
        /** The file the queue is kept in, inside the folder it is given. */
        const val NAME = "waiting.json"
        private val keys = ListSerializer(String.serializer())
    }
}
