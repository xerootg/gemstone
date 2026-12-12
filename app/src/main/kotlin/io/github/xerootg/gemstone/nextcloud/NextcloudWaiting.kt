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
 * is sealed by the key store, and the key stays out of backups and the export. Only the sign-in's
 * one actor (see Nextcloud) writes it.
 */
class NextcloudWaiting(private val values: KeyValues, private val box: SecretBox) {
    /** What was found waiting. */
    sealed interface Found {
        /** A wait to pick up, until [until] on the wall clock. */
        class Resumable(val started: NextcloudLoginFlow.Started, val until: Long) : Found

        /**
         * A wait that cannot be picked up: its token cannot be opened. It is lost, though access
         * may have been granted; [server] is where, when it can still be read.
         */
        class Lost(val server: String?) : Found
    }

    // [until] is wall-clock time: time since boot starts again after a restart. A token the key
    // store could not seal is kept as missing, so the next start still says a sign-in was lost.
    @Serializable
    private class Stored(val server: String, val page: String, val token: String? = null, val until: Long)

    /** [started]'s token sealed, for [save]; null when the key store cannot seal it. Key store work: off the main thread. */
    fun seal(started: NextcloudLoginFlow.Started): String? = try {
        box.seal(started.token)
    } catch (e: Exception) {
        null
    }

    /** Keeps [started] as the sign-in waiting, until [until], with its token already sealed by [seal]. */
    fun save(started: NextcloudLoginFlow.Started, token: String?, until: Long) {
        values.put(KEY, json.encodeToString(Stored.serializer(), Stored(started.server.toString(), started.login, token, until)))
    }

    /** Seals and keeps [started] in one go; for tests and callers with nothing to race. */
    fun save(started: NextcloudLoginFlow.Started, until: Long) = save(started, seal(started), until)

    /** The sign-in waiting when the launcher last ran, or null when there was none. Off the main thread. */
    fun read(): Found? {
        val text = values.get(KEY) ?: return null
        val stored = try {
            json.decodeFromString(Stored.serializer(), text)
        } catch (e: Exception) {
            return Found.Lost(null)
        }
        val server = stored.server.toHttpUrlOrNull() ?: return Found.Lost(null)
        val token = stored.token?.let(box::open) ?: return Found.Lost(server.toString())
        return Found.Resumable(NextcloudLoginFlow.Started(server, stored.page, token), stored.until)
    }

    fun clear() = values.put(KEY, null)

    companion object {
        /** In the sign-ins file, beside the account; left out of the export, as the token is this sign-in's alone. */
        const val KEY = "nextcloud.waiting"
        private val json = Json { ignoreUnknownKeys = true }
    }
}
