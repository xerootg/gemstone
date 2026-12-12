package io.github.xerootg.gemstone.nextcloud

import io.github.xerootg.gemstone.sources.KeyValues
import io.github.xerootg.gemstone.sources.SecretBox
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * App passwords this phone still owes a server a deletion for: one signed out of, or one a server
 * granted for a sign-in that was stopped, replaced, or could not be kept. Each stays here, kept
 * apart from whichever sign-in is current, until the server has deleted it or the owner says it
 * was removed by hand, so neither a later sign-in nor the launcher being closed loses it. The app
 * passwords are sealed by the key store; the list stays out of backups and the export, as the
 * seal is this phone's alone. Only the sign-in's one actor (see Nextcloud) writes it.
 */
class NextcloudCleanup(private val values: KeyValues, private val box: SecretBox) {
    /**
     * One app password to delete at [server]. [appPassword] is sealed, and null when the key
     * store could not seal it or can no longer open it, so it can only be removed by hand.
     * [failed] is set once a deletion has been tried and the server did not hear it, which is
     * when the page shows it. [wait] is the id of the sign-in's wait it was granted for, if any,
     * so a wait still found beside it after a restart is known to be kept here. Never printed whole.
     */
    @Serializable
    data class Entry(
        val id: String,
        val server: String,
        val loginName: String,
        val appPassword: String? = null,
        val failed: Boolean = false,
        val wait: String? = null,
    ) {
        override fun toString() = "Entry($id, password hidden)"
    }

    /** What is owed, as last written; an unreadable list reads as empty. */
    fun read(): List<Entry> = values.get(KEY)?.let {
        try {
            json.decodeFromString(serializer, it)
        } catch (e: Exception) {
            null
        }
    }.orEmpty()

    fun write(entries: List<Entry>) = values.put(KEY, if (entries.isEmpty()) null else json.encodeToString(serializer, entries))

    /** [appPassword] sealed, or null when the key store cannot seal it. Key store work: off the main thread. */
    fun seal(appPassword: String): String? = try {
        box.seal(appPassword)
    } catch (e: Exception) {
        null
    }

    /** A sealed app password opened, or null when this phone's key store can no longer open it. */
    fun open(sealed: String): String? = try {
        box.open(sealed)
    } catch (e: Exception) {
        null
    }

    companion object {
        /** In the sign-ins file, beside the account; left out of the export, as the seal is this phone's alone. */
        const val KEY = "nextcloud.cleanup"
        private val json = Json { ignoreUnknownKeys = true }
        private val serializer = ListSerializer(Entry.serializer())
    }
}
