package io.github.xerootg.gemstone.net

import io.github.xerootg.gemstone.sources.feeds.Blobs
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Changes that could not reach their server, kept on the phone in [blobs] under [name] until they
 * can, so they survive the app being closed: one per key, in the order first made, the latest
 * change to a key replacing the one before. Each feature decides what a key is (a song, a line,
 * a task) and when one is sent; this only keeps them. Every call reads or writes storage, so
 * none is made on the main thread.
 */
class WaitingWrites<T>(private val blobs: Blobs, private val name: String, serializer: KSerializer<T>) {
    private val format = MapSerializer(String.serializer(), serializer)

    /** Every change waiting, by key, the first made first. */
    fun all(): Map<String, T> = synchronized(this) { read() }

    /** Keeps [value] for [key], in place of any change to it already waiting. */
    fun put(key: String, value: T) = synchronized(this) { write(read() + (key to value)) }

    /** Lets [key]'s change go, only while it is still [value] when one is given: a newer change made meanwhile stays. */
    fun remove(key: String, value: T? = null) = synchronized(this) {
        val now = read()
        if (key !in now || (value != null && now[key] != value)) return@synchronized
        write(now - key)
    }

    /** Lets every change go: the account they were for is gone. */
    fun clear() = synchronized(this) { write(emptyMap()) }

    // A file that cannot be read or understood holds nothing that can still be sent.
    private fun read(): Map<String, T> = try {
        blobs.read(name)?.let { json.decodeFromString(format, it) } ?: emptyMap()
    } catch (e: Exception) {
        emptyMap()
    }

    private fun write(all: Map<String, T>) = blobs.write(name, if (all.isEmpty()) null else json.encodeToString(format, all))

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
