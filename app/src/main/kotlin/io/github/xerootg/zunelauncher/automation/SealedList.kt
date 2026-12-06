package io.github.xerootg.zunelauncher.automation

import io.github.xerootg.zunelauncher.sources.KeyValues
import io.github.xerootg.zunelauncher.sources.SecretBox
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * A list the owner keeps in their order, written as one sealed text under [key] with the same
 * key-store seal as server sign-ins, so nothing of it is ever written in plain text. Opening the
 * seal reads the key store, which can be slow, so [load] is called off the main thread; [items]
 * is null until then. [idOf] and [withId] read and set an item's id, which [add] makes new.
 *
 * A sealed list that cannot be opened (the key store was reset, or failed for a moment) is told
 * apart from none: [unreadable] is set, [items] is empty, and every change is refused, so the
 * kept text is not written over until the owner says so with [startOver]; [reload] tries again.
 * A change that cannot be sealed throws, and nothing is kept of it.
 */
open class SealedList<T>(
    private val values: KeyValues,
    private val box: SecretBox,
    private val key: String,
    item: KSerializer<T>,
    private val idOf: (T) -> String,
    private val withId: (T, String) -> T,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    private val serializer = ListSerializer(item)
    private val _items = MutableStateFlow<List<T>?>(null)
    val items: StateFlow<List<T>?> = _items

    private val _unreadable = MutableStateFlow(false)

    /** Whether a kept list exists that could not be opened or read. */
    val unreadable: StateFlow<Boolean> = _unreadable

    @Synchronized
    fun load() {
        if (_items.value != null) return
        val sealed = values.get(key)
        val list = sealed?.let {
            try {
                box.open(it)?.let { plain -> json.decodeFromString(serializer, plain) }
            } catch (e: Exception) {
                null
            }
        }
        _unreadable.value = sealed != null && list == null
        _items.value = list.orEmpty()
    }

    /** Opens the kept list again; for a key store that failed for a moment. */
    @Synchronized
    fun reload() {
        _items.value = null
        load()
    }

    /** Drops a kept list that cannot be read, on the owner's word, so new items can be kept. */
    @Synchronized
    fun startOver() {
        values.put(key, box.seal(json.encodeToString(serializer, emptyList())))
        _unreadable.value = false
        _items.value = emptyList()
    }

    /** Adds [item] at the end, under a new id, and returns it as kept. */
    @Synchronized
    fun add(item: T): T {
        val kept = withId(item, newId())
        write(current() + kept)
        return kept
    }

    /** Replaces the item with [item]'s id, keeping its place. */
    @Synchronized
    fun edit(item: T) = write(current().map { if (idOf(it) == idOf(item)) item else it })

    /** Moves the item [id] [by] steps, up when negative; it stops at either end. */
    @Synchronized
    fun move(id: String, by: Int) {
        val list = current().toMutableList()
        val from = list.indexOfFirst { idOf(it) == id }
        if (from < 0) return
        val to = (from + by).coerceIn(0, list.lastIndex)
        if (to == from) return
        list.add(to, list.removeAt(from))
        write(list)
    }

    @Synchronized
    fun remove(id: String) = write(current().filter { idOf(it) != id })

    /** Runs [block] with no change to the list in between: what it reads stays so until it returns. */
    fun <R> holding(block: () -> R): R = synchronized(this, block)

    private fun current(): List<T> {
        load()
        return _items.value.orEmpty()
    }

    private fun write(list: List<T>) {
        // Never over a list that could not be read: it may read again, and only the owner drops it.
        check(!_unreadable.value) { "the kept list could not be read" }
        // Sealed first: a seal that fails leaves both the kept text and the list as they were.
        values.put(key, box.seal(json.encodeToString(serializer, list)))
        _items.value = list
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
