package io.github.xerootg.zunelauncher.data

import io.github.xerootg.zunelauncher.sources.feeds.Blobs
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * The apps whose shortcut pins the system has not been told yet, kept in [blobs] so they
 * outlive the process: an import's pins wait for the launcher to become the home app, which may
 * be several starts later. Holds app keys only, nothing secret.
 *
 * [ready] says whether the system can be told now; [pin] tells it for one app. An app leaves the
 * queue only once it has been told, so one cut short by the process ending is told at a later start.
 * Told means [pin] returned: if it could not reach the system then (a work profile locked at that
 * moment), the app is not kept waiting, and its pins are told again at its next change.
 *
 * The set in memory is the truth for this process: storage that cannot be read starts it empty,
 * and one that cannot be written only loses the wait across a restart. [warn] hears either, by
 * kind only. Main thread only.
 */
class PinQueue(
    private val blobs: Blobs,
    private val ready: () -> Boolean,
    private val pin: (String) -> Unit,
    private val warn: (String) -> Unit = {},
) {
    private val waiting: MutableSet<String> = read()

    /** Tells the system about [appKey]'s pins now, or keeps it waiting until it can be told. */
    fun keep(appKey: String) {
        if (!ready()) {
            if (waiting.add(appKey)) write()
            return
        }
        pin(appKey)
        if (waiting.remove(appKey)) write()
    }

    /** Keeps every app in [appKeys] waiting, to be told by the next [flush] that can. */
    fun addAll(appKeys: Collection<String>) {
        if (waiting.addAll(appKeys)) write()
    }

    /** Tells the system about every app waiting, if it can be told now. */
    fun flush() {
        if (ready()) waiting.toList().forEach(::keep)
    }

    // A queue that cannot be read is started afresh: it only ever repeats what the pins on home say.
    private fun read(): MutableSet<String> = runCatching { blobs.read(NAME)?.let { Json.decodeFromString(keys, it) } }
        .onFailure { warn("the pins waiting could not be read: ${it.javaClass.simpleName}") }
        .getOrNull()
        .orEmpty()
        .toMutableSet()

    private fun write() {
        runCatching { blobs.write(NAME, if (waiting.isEmpty()) null else Json.encodeToString(keys, waiting.sorted())) }
            .onFailure { warn("the pins waiting could not be kept: ${it.javaClass.simpleName}") }
    }

    companion object {
        /** The file the queue is kept in, inside the folder it is given. */
        const val NAME = "waiting.json"
        private val keys = ListSerializer(String.serializer())
    }
}
