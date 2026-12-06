package io.github.xerootg.zunelauncher.automation

import io.github.xerootg.zunelauncher.sources.KeyValues
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * One entity the owner chose to show, with the name it had when last seen, so its row keeps a
 * name while the server cannot be reached.
 */
@Serializable
data class Chosen(val id: String, val name: String)

/**
 * Which of a server's entities the owner chose to show in each section, in their order. Kept
 * in plain preferences, since an entity id is no secret; one list per server and section, and
 * none at all until the owner first chooses (which is how a page knows to offer the choice).
 */
class ChoiceStore(private val values: KeyValues) {
    private val _lists = MutableStateFlow<Map<String, List<Chosen>?>>(emptyMap())

    /**
     * The chosen list for [account] and [section], or null until the owner has chosen. Only
     * reads: a list not changed yet is read from storage (once, then kept), so asking from a
     * screen as it is drawn writes nothing.
     */
    fun chosen(account: String, section: String): List<Chosen>? {
        val key = key(account, section)
        val lists = _lists.value
        if (key in lists) return lists[key]
        synchronized(stored) {
            if (key !in stored) stored[key] = read(key)
            return stored[key]
        }
    }

    // Lists read from storage and not changed since, so a screen drawn each second does not
    // decode them each time; kept apart from [lists], since reading must not tell anyone.
    private val stored = HashMap<String, List<Chosen>?>()

    /** Every list changed so far, for screens to follow. */
    val lists: StateFlow<Map<String, List<Chosen>?>> = _lists

    /** Shows [entity] at the end of the list when [on], otherwise takes it out. */
    fun toggle(account: String, section: String, entity: Chosen, on: Boolean) {
        val now = chosen(account, section).orEmpty().filter { it.id != entity.id }
        write(account, section, if (on) now + entity else now)
    }

    /** Moves [id] [by] steps in the list, up when negative; it stops at either end. */
    fun move(account: String, section: String, id: String, by: Int) {
        val list = chosen(account, section).orEmpty().toMutableList()
        val from = list.indexOfFirst { it.id == id }
        if (from < 0) return
        val to = (from + by).coerceIn(0, list.lastIndex)
        if (to == from) return
        list.add(to, list.removeAt(from))
        write(account, section, list)
    }

    /** Keeps the names the server now reports for chosen entities, when any changed. */
    fun rename(account: String, section: String, names: Map<String, String>) {
        val list = chosen(account, section) ?: return
        val renamed = list.map { chosen -> names[chosen.id]?.takeIf { it != chosen.name }?.let { chosen.copy(name = it) } ?: chosen }
        if (renamed != list) write(account, section, renamed)
    }

    /** Forgets every list of [account]; called when a different server signs in. */
    fun forget(account: String, sections: List<String>) {
        sections.forEach { values.put(key(account, it), null) }
        synchronized(stored) { sections.forEach { stored.remove(key(account, it)) } }
        _lists.update { lists -> lists.filterKeys { k -> sections.none { k == key(account, it) } } }
    }

    private fun write(account: String, section: String, list: List<Chosen>) {
        val key = key(account, section)
        values.put(key, json.encodeToString(ListSerializer(Chosen.serializer()), list))
        synchronized(stored) { stored.remove(key) }
        _lists.update { it + (key to list) }
    }

    private fun read(key: String): List<Chosen>? = values.get(key)?.let {
        try {
            json.decodeFromString(ListSerializer(Chosen.serializer()), it)
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        /** Every chosen list is kept under this, its server's account and its section. */
        const val PREFIX = "chosen:"

        fun key(account: String, section: String) = "$PREFIX$account:$section"
        private val json = Json { ignoreUnknownKeys = true }
    }
}
