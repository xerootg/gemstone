package io.github.xerootg.zunelauncher.earbuds

import io.github.xerootg.zunelauncher.earbuds.capod.ProximityKeys
import io.github.xerootg.zunelauncher.sources.KeyValues
import io.github.xerootg.zunelauncher.sources.SecretBox

/** One set's keys, either of which may be missing; held in memory only while in use. */
class SetKeys(val identity: ByteArray?, val encryption: ByteArray?) {
    // Never printed: the keys are secrets.
    override fun toString() = "SetKeys"
}

/**
 * The keys of the sets that handed them over, by each set's address, all sealed together with
 * the Keystore-backed box: neither a key nor which set it belongs to is ever kept in plain. The
 * preferences they are written to are left out of every backup, as nothing sealed on this phone
 * could be opened on another.
 */
class EarbudsKeys(private val values: KeyValues, private val box: SecretBox) {
    /** The keys kept for the set at [address], or null when none are. */
    @Synchronized
    fun keys(address: String): SetKeys? = read()[address]

    /** Keeps the keys of the set at [address]; a key it did not hand over this time keeps the one kept before. */
    @Synchronized
    fun save(address: String, identity: ByteArray?, encryption: ByteArray?) {
        val all = read()
        val before = all[address]
        val next = SetKeys(identity?.takeIf(::isKey) ?: before?.identity, encryption?.takeIf(::isKey) ?: before?.encryption)
        if (next.identity == null && next.encryption == null) return
        write(all + (address to next))
    }

    /** Deletes the keys of the set at [address]. */
    @Synchronized
    fun forget(address: String) {
        val all = read()
        if (address in all) write(all - address)
    }

    private fun isKey(key: ByteArray) = key.size == ProximityKeys.KEY_BYTES

    // One line a set: its address, then each key in hex, or "-" for one missing. A store that
    // cannot be opened (the phone's key store was reset) reads as empty.
    private fun read(): Map<String, SetKeys> {
        val plain = values.get(KEY)?.let(box::open) ?: return emptyMap()
        return plain.lines().mapNotNull { line ->
            val parts = line.split(' ')
            if (parts.size != 3) return@mapNotNull null
            parts[0] to SetKeys(unhex(parts[1]), unhex(parts[2]))
        }.toMap()
    }

    private fun write(all: Map<String, SetKeys>) {
        if (all.isEmpty()) {
            values.put(KEY, null)
            return
        }
        val plain = all.entries.joinToString("\n") { (address, keys) -> "$address ${hex(keys.identity)} ${hex(keys.encryption)}" }
        values.put(KEY, box.seal(plain))
    }

    private fun hex(key: ByteArray?) = key?.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') } ?: "-"

    private fun unhex(text: String): ByteArray? {
        if (text == "-" || text.length != ProximityKeys.KEY_BYTES * 2) return null
        return ByteArray(ProximityKeys.KEY_BYTES) { text.substring(it * 2, it * 2 + 2).toIntOrNull(16)?.toByte() ?: return null }
    }

    private companion object {
        const val KEY = "keys"
    }
}
