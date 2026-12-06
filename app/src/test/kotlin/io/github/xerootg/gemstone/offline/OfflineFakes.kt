package io.github.xerootg.gemstone.offline

import io.github.xerootg.gemstone.sources.KeyValues

/** Settings kept in a map. */
internal class MemoryValues(private val map: MutableMap<String, String> = mutableMapOf()) : KeyValues {
    override fun get(key: String) = map[key]

    override fun put(key: String, value: String?) {
        if (value == null) map.remove(key) else map[key] = value
    }
}
