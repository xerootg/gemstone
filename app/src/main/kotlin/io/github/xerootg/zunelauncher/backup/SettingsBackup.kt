package io.github.xerootg.zunelauncher.backup

import io.github.xerootg.zunelauncher.data.StoredFiles
import io.github.xerootg.zunelauncher.sources.SecretBox
import io.github.xerootg.zunelauncher.sources.feeds.Blobs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** One preference file: every value by key, and writing a whole new set at once. */
interface SettingFile {
    fun read(): Map<String, *>

    /** Replaces everything kept with [values], written before it returns; throws when it cannot be. */
    fun replace(values: Map<String, Any>)
}

/** One whole file kept as text: [name] in [blobs]. */
class TextFile(private val blobs: Blobs, private val name: String) {
    fun read(): String? = blobs.read(name)

    fun write(text: String?) = blobs.write(name, text)
}

/** An export, sealed: the file's bytes, and how many sealed values could not be opened and were left out. */
class Exported(val bytes: ByteArray, val leftOut: Int)

/** What opening an export gave: the settings in it, or why there are none. */
sealed interface Restore {
    class Ready(val snapshot: Snapshot) : Restore {
        override fun toString() = "Ready"
    }

    data object NotSettings : Restore
    data object Newer : Restore
    data object WrongOrDamaged : Restore
}

/**
 * How an import waiting ended at start: written in full, given up on, or not written this time
 * and left to be tried again at the next start.
 */
enum class Applied { Done, Dropped, Retrying }

/**
 * Exports every setting to one file sealed with the owner's passphrase, and imports one back.
 *
 * Exporting opens each value the key store seals, only here, and puts it opened into the payload,
 * which is sealed before it leaves memory. Importing opens and reads the whole file before
 * anything is touched, so a wrong passphrase or a damaged file changes nothing. What it holds
 * then replaces what is here (nothing is merged), in two steps: [stage] seals every secret again
 * with this install's key store and keeps the result, as sealed as the settings themselves are;
 * at the next start, before anything reads a setting, [applyStaged] writes it over each file and
 * drops it. So nothing still running can write an old value back over the new ones.
 *
 * [files] are the preference files by name, [texts] the whole files by their name in the
 * export, [box] the key store's seal, and [staged] where an import waits for the restart.
 * [warn] hears what went wrong, by kind only.
 */
class SettingsBackup(
    private val files: Map<String, SettingFile>,
    private val texts: Map<String, TextFile>,
    private val box: SecretBox,
    private val staged: Blobs,
    private val warn: (String) -> Unit = {},
) {
    /** Every setting as it stands, secrets opened; with how many sealed values could not be opened. */
    fun snapshot(): Pair<Snapshot, Int> {
        var unopened = 0
        val settings = SettingAreas.mapNotNull { area ->
            val file = files[area.file] ?: return@mapNotNull null
            val values = file.read().mapNotNull { (key, value) ->
                if (area.leftOut(key)) return@mapNotNull null
                val field = area.sealedFields[key]
                val stored = when {
                    area.sealed(key) && value is String -> box.open(value)?.let { Stored.Secret(it) }
                    field != null && value is String -> openField(value, field)
                    else -> return@mapNotNull plain(value)?.let { key to it }
                }
                if (stored == null) unopened++
                stored?.let { key to it }
            }.toMap()
            area.file to values
        }.toMap()
        val kept = texts.mapNotNull { (name, file) -> file.read()?.let { name to it } }.toMap()
        return Snapshot(settings, kept) to unopened
    }

    /** Seals every setting under [passphrase]. Does key store work and a slow key derivation: never on the main thread. */
    fun export(passphrase: CharArray, params: KdfParams = KdfParams.Default): Exported {
        val (snapshot, unopened) = snapshot()
        val plain = json.encodeToString(Snapshot.serializer(), snapshot).toByteArray(Charsets.UTF_8)
        return try {
            Exported(BackupFile.seal(plain, passphrase, params), unopened)
        } finally {
            plain.fill(0)
        }
    }

    /** Opens and reads [file] with [passphrase]; changes nothing. A slow key derivation: never on the main thread. */
    fun open(file: ByteArray, passphrase: CharArray): Restore = when (val opened = BackupFile.open(file, passphrase)) {
        Opened.NotSettings -> Restore.NotSettings
        Opened.Newer -> Restore.Newer
        Opened.WrongOrDamaged -> Restore.WrongOrDamaged
        is Opened.Plain -> try {
            val snapshot = json.decodeFromString(Snapshot.serializer(), String(opened.bytes, Charsets.UTF_8))
            if (carriesSecretsOpened(snapshot)) Restore.Ready(snapshot) else Restore.WrongOrDamaged
        } catch (e: Exception) {
            // It opened, so the passphrase was right and nothing was changed on the way: a
            // payload this version cannot read was made by a later one.
            Restore.Newer
        } finally {
            opened.bytes.fill(0)
        }
    }

    /**
     * Seals [snapshot]'s secrets with this install's key store and keeps it for [applyStaged] at
     * the next start. Every secret is sealed before anything is written, so a key store that
     * refuses (it throws) leaves everything as it was.
     */
    fun stage(snapshot: Snapshot) {
        val sealed = Snapshot(
            snapshot.settings.mapValues { (_, values) -> values.mapValues { (_, value) -> seal(value) } },
            snapshot.files,
        )
        staged.write(STAGED, json.encodeToString(Snapshot.serializer(), sealed))
        // A new import gets every start it is owed, whatever an earlier one used up.
        staged.write(TRIES, null)
    }

    /** Whether an import waits for the restart. */
    fun hasStaged(): Boolean = staged.has(STAGED)

    /**
     * Writes an import that waits over every file it covers, then drops it; call at start, before
     * anything reads a setting. A file this version knows that the import does not hold is
     * emptied, as it was empty where the export was made; values only this install keeps stay.
     * Gives how it ended, or null when nothing waited. Throws when a file cannot be written; the
     * import then stays for the next start, but only for [MOST_TRIES] starts in all, so one that
     * can never be written does not go over the owner's later changes at every start.
     * [beforeDone] runs once everything is written and before the import is dropped, so work
     * that follows from it is never lost to the process ending between the two; it runs again if
     * the import is written again, so it must be safe to repeat.
     */
    fun applyStaged(beforeDone: () -> Unit = {}): Applied? {
        val text = staged.read(STAGED) ?: return null
        // Counted before trying, so a start that dies part way counts too.
        val tries = (staged.read(TRIES)?.toIntOrNull() ?: 0) + 1
        if (tries > MOST_TRIES) {
            warn("an import waiting failed $MOST_TRIES starts in a row and was dropped")
            drop()
            return Applied.Dropped
        }
        staged.write(TRIES, tries.toString())
        val snapshot = try {
            json.decodeFromString(Snapshot.serializer(), text)
        } catch (e: Exception) {
            warn("an import waiting could not be read: ${e.javaClass.simpleName}")
            drop()
            return Applied.Dropped
        }
        // The listens waiting go first and come back last, after the sign-ins they are reported
        // to, so however far a start gets they never sit beside an account they were not made
        // for: a start that stops part way leaves none waiting, and the next start writes them.
        // The other whole files and the plain settings come before the sign-ins, so the old
        // sign-ins may meet new data, never new sign-ins old data.
        texts[FileAreas.LISTENS]?.write(null)
        texts.filterKeys { it != FileAreas.LISTENS }.forEach { (name, file) -> file.write(snapshot.files[name]) }
        for (area in SettingAreas.sortedBy { it.file == StoredFiles.SIGN_INS }) {
            val file = files[area.file] ?: continue
            val own = file.read().filterKeys(area.leftOut)
            val incoming = snapshot.settings[area.file].orEmpty().filterKeys { !area.leftOut(it) }
                .mapNotNull { (key, value) -> written(value)?.let { key to it } }.toMap()
            @Suppress("UNCHECKED_CAST")
            file.replace((own as Map<String, Any>) + incoming)
        }
        texts[FileAreas.LISTENS]?.write(snapshot.files[FileAreas.LISTENS])
        beforeDone()
        drop()
        return Applied.Done
    }

    private fun drop() {
        staged.write(STAGED, null)
        staged.write(TRIES, null)
    }

    // Whether every value the key store seals here comes as a secret, as this launcher's exports
    // carry them: one in plain under such a key would be written to the phone unsealed. A value
    // with one sealed field may come in plain only as an object without that field, as one
    // signed out is kept. One carried with a field opened must name the very field sealed under
    // its key and hold it as text: staging seals only the field the value names, so any other
    // name would let the real one through in plain.
    private fun carriesSecretsOpened(snapshot: Snapshot): Boolean = SettingAreas.all { area ->
        snapshot.settings[area.file].orEmpty().all { (key, value) ->
            val field = area.sealedFields[key]
            when {
                area.sealed(key) -> value is Stored.Secret
                field != null -> when (value) {
                    is Stored.SecretIn -> value.field == field && holdsText(value.json, field)
                    is Stored.Text -> lacks(value.value, field)
                    else -> false
                }
                // Nothing else is sealed, so a secret under any other key is not this launcher's.
                else -> value !is Stored.Secret && value !is Stored.SecretIn
            }
        }
    }

    private fun holdsText(text: String, field: String): Boolean =
        objectOf(text)?.get(field)?.let { it is JsonPrimitive && it.isString } ?: false

    private fun lacks(text: String, field: String): Boolean = objectOf(text)?.let { field !in it } ?: false

    private fun objectOf(text: String): JsonObject? = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()

    // A sealed field opened in place, or null when it cannot be opened.
    private fun openField(value: String, field: String): Stored? {
        val obj = runCatching { json.parseToJsonElement(value).jsonObject }.getOrNull() ?: return null
        val sealed = obj[field]?.jsonPrimitive?.contentOrNull ?: return Stored.Text(value)
        val opened = box.open(sealed) ?: return null
        return Stored.SecretIn(JsonObject(obj + (field to JsonPrimitive(opened))).toString(), field)
    }

    private fun seal(value: Stored): Stored = when (value) {
        is Stored.Secret -> Stored.Text(box.seal(value.value))
        is Stored.SecretIn -> {
            val obj = json.parseToJsonElement(value.json).jsonObject
            val opened = obj[value.field]?.jsonPrimitive?.contentOrNull
            Stored.Text(if (opened == null) value.json else JsonObject(obj + (value.field to JsonPrimitive(box.seal(opened)))).toString())
        }
        else -> value
    }

    private companion object {
        const val STAGED = "restore.json"
        const val TRIES = "restore.tries"
        const val MOST_TRIES = 3
        val json = Json { ignoreUnknownKeys = true }

        // A preference's value as carried; one of a type preferences cannot hold is left out.
        fun plain(value: Any?): Stored? = when (value) {
            is String -> Stored.Text(value)
            is Boolean -> Stored.Flag(value)
            is Int -> Stored.Whole(value)
            is Long -> Stored.Big(value)
            is Float -> Stored.Decimal(value)
            is Set<*> -> Stored.Texts(value.filterIsInstance<String>().sorted())
            else -> null
        }

        // What goes into a preference file; a secret not sealed again is never written.
        fun written(value: Stored): Any? = when (value) {
            is Stored.Text -> value.value
            is Stored.Flag -> value.value
            is Stored.Whole -> value.value
            is Stored.Big -> value.value
            is Stored.Decimal -> value.value
            is Stored.Texts -> value.value.toSet()
            is Stored.Secret, is Stored.SecretIn -> null
        }
    }
}
