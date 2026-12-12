package io.github.xerootg.gemstone.nextcloud

import io.github.xerootg.gemstone.sources.KeyValues
import io.github.xerootg.gemstone.sources.SecretBox
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * A sign-in waiting for the owner to grant access, kept beside the account. The owner spends
 * that wait in the browser, where the phone may close the launcher; the server makes the app
 * password the moment access is granted, so a wait held only in memory would leave one no one
 * collects. Kept here, the wait is picked up again when the launcher next starts. The poll token
 * is sealed by the key store, and the key stays out of backups and the export.
 */
class NextcloudWaiting(private val values: KeyValues, private val box: SecretBox) {
    /** What was found waiting. */
    sealed interface Found {
        /** A wait to pick up, until [until] on the wall clock. */
        class Resumable(val started: NextcloudLoginFlow.Started, val until: Long) : Found

        /** A wait whose token this phone cannot open: it is lost, though access may have been granted. */
        data object Lost : Found
    }

    // [until] is wall-clock time: time since boot starts again after a restart. A token the key
    // store could not seal is kept as missing, so the next start still says a sign-in was lost.
    @Serializable
    private class Stored(val server: String, val page: String, val token: String? = null, val until: Long)

    /** Keeps [started] as the sign-in waiting, until [until]. Key store work: off the main thread. */
    fun save(started: NextcloudLoginFlow.Started, until: Long) {
        val token = try {
            box.seal(started.token)
        } catch (e: Exception) {
            null
        }
        values.put(KEY, json.encodeToString(Stored.serializer(), Stored(started.server.toString(), started.login, token, until)))
    }

    /** The sign-in waiting when the launcher last ran, or null when there was none. Off the main thread. */
    fun read(): Found? {
        val text = values.get(KEY) ?: return null
        val stored = try {
            json.decodeFromString(Stored.serializer(), text)
        } catch (e: Exception) {
            return Found.Lost
        }
        val server = stored.server.toHttpUrlOrNull() ?: return Found.Lost
        val token = stored.token?.let(box::open) ?: return Found.Lost
        return Found.Resumable(NextcloudLoginFlow.Started(server, stored.page, token), stored.until)
    }

    fun clear() = values.put(KEY, null)

    companion object {
        /** In the sign-ins file, beside the account; left out of the export, as the token is this sign-in's alone. */
        const val KEY = "nextcloud.waiting"
        private val json = Json { ignoreUnknownKeys = true }
    }
}
