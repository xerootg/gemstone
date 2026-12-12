package io.github.xerootg.gemstone.data

import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.xerootg.gemstone.settings.refusedOnce

/**
 * How the owner last answered each permission question, kept in [store], a file of its own
 * that backups and the settings export leave out (see [StoredFiles.PERMISSION_ANSWERS]): what
 * the system has granted or refused holds for this install alone, so these marks do too.
 *
 * Marks an older version kept in the settings file ([settings]) are moved here the first time,
 * so a later backup of that file no longer carries them.
 */
class PermissionAnswers(private val store: SharedPreferences, settings: SharedPreferences) {
    init {
        val old = settings.all.filterKeys { it.startsWith(ASKED) || it.startsWith(REFUSED) }
        if (old.isNotEmpty()) {
            store.edit {
                for ((key, value) in old) if (value is Boolean && !store.contains(key)) putBoolean(key, value)
            }
            settings.edit { old.keys.forEach(::remove) }
        }
    }

    /**
     * Whether the owner has refused [permission] before (see refusedOnce). Android only says
     * "refused for good" by not showing its question, which looks the same as "never asked".
     */
    fun hasRefused(permission: String) = store.getBoolean("$REFUSED$permission", false)

    /**
     * Keeps how a question about [permission] just came back, [rationale] read straight after
     * it: that it was asked, and whether that was a refusal (see refusedOnce). An allow clears
     * an old refusal, so access taken back later in system settings is asked for afresh.
     */
    fun noteAnswer(permission: String, granted: Boolean, rationale: Boolean) {
        val askedBefore = store.getBoolean("$ASKED$permission", false)
        store.edit {
            putBoolean("$ASKED$permission", true)
            when {
                granted -> remove("$REFUSED$permission")
                refusedOnce(granted, rationale, askedBefore) -> putBoolean("$REFUSED$permission", true)
            }
        }
    }

    companion object {
        /** Whether a permission was asked for is kept under this and its name. */
        const val ASKED = "asked:"

        /** Whether the owner refused a permission is kept under this and its name. */
        const val REFUSED = "refused:"
    }
}
