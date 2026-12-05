package io.github.xerootg.zunelauncher.automation.webhooks

import io.github.xerootg.zunelauncher.sources.KeyValues
import io.github.xerootg.zunelauncher.sources.SecretBox
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * The owner's web hooks, in their order, kept as one sealed text with the same key-store seal
 * as server sign-ins: a hook's address, headers and body are never written in plain text. Its
 * name is sealed here too, but a hook pinned to home has its name kept with the pin, in plain
 * preferences like every other pin. Opening the seal reads the key store, which can be slow, so [load] is
 * called off the main thread; [hooks] is null until then.
 *
 * A sealed list that cannot be opened (the key store was reset, or failed for a moment) is told
 * apart from none: [unreadable] is set, [hooks] is empty, and every change is refused, so the
 * kept text is not written over until the owner says so with [startOver]; [reload] tries again.
 * A change that cannot be sealed throws, and nothing is kept of it.
 */
class WebHookStore(
    private val values: KeyValues,
    private val box: SecretBox,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    private val _hooks = MutableStateFlow<List<WebHook>?>(null)
    val hooks: StateFlow<List<WebHook>?> = _hooks

    private val _unreadable = MutableStateFlow(false)

    /** Whether a kept list exists that could not be opened or read. */
    val unreadable: StateFlow<Boolean> = _unreadable

    @Synchronized
    fun load() {
        if (_hooks.value != null) return
        val sealed = values.get(KEY)
        val list = sealed?.let {
            try {
                box.open(it)?.let { plain -> json.decodeFromString(ListSerializer(WebHook.serializer()), plain) }
            } catch (e: Exception) {
                null
            }
        }
        _unreadable.value = sealed != null && list == null
        _hooks.value = list.orEmpty()
    }

    /** Opens the kept list again; for a key store that failed for a moment. */
    @Synchronized
    fun reload() {
        _hooks.value = null
        load()
    }

    /** Drops a kept list that cannot be read, on the owner's word, so new hooks can be kept. */
    @Synchronized
    fun startOver() {
        values.put(KEY, box.seal(json.encodeToString(ListSerializer(WebHook.serializer()), emptyList())))
        _unreadable.value = false
        _hooks.value = emptyList()
    }

    /** Adds [hook] at the end, under a new id, and returns it as kept. */
    @Synchronized
    fun add(hook: WebHook): WebHook {
        val kept = hook.copy(id = newId())
        write(current() + kept)
        return kept
    }

    /** Replaces the hook with [hook]'s id, keeping its place. */
    @Synchronized
    fun edit(hook: WebHook) = write(current().map { if (it.id == hook.id) hook else it })

    /** Moves the hook [id] [by] steps, up when negative; it stops at either end. */
    @Synchronized
    fun move(id: String, by: Int) {
        val list = current().toMutableList()
        val from = list.indexOfFirst { it.id == id }
        if (from < 0) return
        val to = (from + by).coerceIn(0, list.lastIndex)
        if (to == from) return
        list.add(to, list.removeAt(from))
        write(list)
    }

    @Synchronized
    fun remove(id: String) = write(current().filter { it.id != id })

    private fun current(): List<WebHook> {
        load()
        return _hooks.value.orEmpty()
    }

    private fun write(hooks: List<WebHook>) {
        // Never over a list that could not be read: it may read again, and only the owner drops it.
        check(!_unreadable.value) { "the kept web hooks could not be read" }
        // Sealed first: a seal that fails leaves both the kept text and the list as they were.
        values.put(KEY, box.seal(json.encodeToString(ListSerializer(WebHook.serializer()), hooks)))
        _hooks.value = hooks
    }

    companion object {
        /** The preference the sealed list is kept under. */
        const val KEY = "webhooks"

        /** The line for a kept list that cannot be read. */
        const val UNREADABLE = "the saved web hooks could not be read on this phone"
        private val json = Json { ignoreUnknownKeys = true }
    }
}
