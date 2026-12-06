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
 * Main thread only.
 */
class PinQueue(private val blobs: Blobs, private val ready: () -> Boolean, private val pin: (String) -> Unit) {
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
    private fun read(): MutableSet<String> = blobs.read(NAME)
        ?.let { runCatching { Json.decodeFromString(keys, it) }.getOrNull() }
        .orEmpty()
        .toMutableSet()

    private fun write() = blobs.write(NAME, if (waiting.isEmpty()) null else Json.encodeToString(keys, waiting.sorted()))

    companion object {
        /** The file the queue is kept in, inside the folder it is given. */
        const val NAME = "waiting.json"
        private val keys = ListSerializer(String.serializer())
    }
}
