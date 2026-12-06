package io.github.xerootg.zunelauncher.earbuds

import io.github.xerootg.zunelauncher.earbuds.capod.BudSetting
import io.github.xerootg.zunelauncher.earbuds.capod.ProximityKeys
import io.github.xerootg.zunelauncher.sources.KeyValues
import io.github.xerootg.zunelauncher.sources.SecretBox

/** One set's keys, either of which may be missing; held in memory only while in use. */
class SetKeys(val identity: ByteArray?, val encryption: ByteArray?) {
    // Never printed: the keys are secrets.
    override fun toString() = "SetKeys"
}

/** Which of a set's keys are kept. */
enum class KeptKeys { None, Identity, Encryption, Both }

/** Which of [keys] are there. */
fun keptKeys(keys: SetKeys?): KeptKeys = when {
    keys?.identity != null && keys.encryption != null -> KeptKeys.Both
    keys?.identity != null -> KeptKeys.Identity
    keys?.encryption != null -> KeptKeys.Encryption
    else -> KeptKeys.None
}

/**
 * What is kept for each set by its address: the keys it handed over, and the values last sent from
 * this phone for the settings sets never report (see [BudSetting.echoed]), so a later start builds
 * on what was chosen rather than on a guess. All of it is sealed together with the Keystore-backed
 * box: neither a key, a choice nor which set it belongs to is ever kept in plain. The preferences it
 * is written to are left out of every backup, as nothing sealed on this phone could be opened on
 * another.
 */
class EarbudsKeys(private val values: KeyValues, private val box: SecretBox) {
    private class Entry(val keys: SetKeys, val sent: Map<BudSetting, Int>) {
        val empty get() = keys.identity == null && keys.encryption == null && sent.isEmpty()
    }

    /** The keys kept for the set at [address], or null when none are. */
    @Synchronized
    fun keys(address: String): SetKeys? = read()[address]?.keys?.takeIf { it.identity != null || it.encryption != null }

    /** The values last sent to the set at [address] for the settings it never reports. */
    @Synchronized
    fun sent(address: String): Map<BudSetting, Int> = read()[address]?.sent.orEmpty()

    /** Keeps the keys of the set at [address]; a key it did not hand over this time keeps the one kept before. */
    @Synchronized
    fun save(address: String, identity: ByteArray?, encryption: ByteArray?) {
        val all = read()
        val before = all[address]
        val keys = SetKeys(identity?.takeIf(::isKey) ?: before?.keys?.identity, encryption?.takeIf(::isKey) ?: before?.keys?.encryption)
        put(all, address, Entry(keys, before?.sent.orEmpty()))
    }

    /** Keeps [sent] as the values last sent to the set at [address] for the settings it never reports. */
    @Synchronized
    fun remember(address: String, sent: Map<BudSetting, Int>) {
        val all = read()
        put(all, address, Entry(all[address]?.keys ?: SetKeys(null, null), sent.filterKeys { !it.echoed }))
    }

    /** Deletes everything kept for the set at [address]. */
    @Synchronized
    fun forget(address: String) {
        val all = read()
        if (address in all) write(all - address)
    }

    private fun put(all: Map<String, Entry>, address: String, entry: Entry) {
        if (entry.empty) {
            if (address in all) write(all - address)
        } else {
            write(all + (address to entry))
        }
    }

    private fun isKey(key: ByteArray) = key.size == ProximityKeys.KEY_BYTES

    // One line a set: its address, each key in hex or "-" for one missing, then its sent values as
    // name=value pairs or "-". A store that cannot be opened (the phone's key store was reset)
    // reads as empty; a line from before the values were kept has no fourth part.
    private fun read(): Map<String, Entry> {
        val plain = values.get(KEY)?.let(box::open) ?: return emptyMap()
        return plain.lines().mapNotNull { line ->
            val parts = line.split(' ')
            if (parts.size != 3 && parts.size != 4) return@mapNotNull null
            parts[0] to Entry(SetKeys(unhex(parts[1]), unhex(parts[2])), parts.getOrNull(3)?.let(::readSent).orEmpty())
        }.toMap()
    }

    private fun write(all: Map<String, Entry>) {
        if (all.isEmpty()) {
            values.put(KEY, null)
            return
        }
        val plain = all.entries.joinToString("\n") { (address, entry) ->
            "$address ${hex(entry.keys.identity)} ${hex(entry.keys.encryption)} ${writeSent(entry.sent)}"
        }
        values.put(KEY, box.seal(plain))
    }

    private fun writeSent(sent: Map<BudSetting, Int>) =
        if (sent.isEmpty()) "-" else sent.entries.joinToString(",") { (setting, value) -> "${setting.name}=$value" }

    private fun readSent(text: String): Map<BudSetting, Int> {
        if (text == "-") return emptyMap()
        return text.split(',').mapNotNull { pair ->
            val (name, value) = pair.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
            val setting = BudSetting.entries.firstOrNull { it.name == name && !it.echoed } ?: return@mapNotNull null
            setting to (value.toIntOrNull() ?: return@mapNotNull null)
        }.toMap()
    }

    private fun hex(key: ByteArray?) = key?.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') } ?: "-"

    private fun unhex(text: String): ByteArray? {
        if (text == "-" || text.length != ProximityKeys.KEY_BYTES * 2) return null
        return ByteArray(ProximityKeys.KEY_BYTES) { text.substring(it * 2, it * 2 + 2).toIntOrNull(16)?.toByte() ?: return null }
    }

    internal companion object {
        /** Everything kept, sealed as one value. */
        const val KEY = "keys"
    }
}
