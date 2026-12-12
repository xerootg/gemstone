package io.github.xerootg.gemstone.nextcloud

import io.github.xerootg.gemstone.sources.KeyValues
import io.github.xerootg.gemstone.sources.SecretBox
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The waits for access the server still keeps open, kept beside the account. The owner spends a
 * wait in the browser, where the phone may close the launcher; the server makes the app password
 * the moment access is granted, so a wait held only in memory would leave one no one collects.
 * Kept here, each wait is picked up again when the launcher next starts.
 *
 * Each wait has an id of its own and is one of two kinds: the sign-in current, or one stopped or
 * replaced that is still asked, silently, until the server lets its token go (draining), so a
 * grant made for it is collected and deleted. A wait is marked collected once its app password
 * has been handed over, as its token is then used up: one still found after a restart had its app
 * password lost with the launcher. A wait leaves only by its own id, so ending one never touches
 * another. The poll tokens are sealed by the key store, and the key stays out of backups and the
 * export. Only the sign-in's one actor (see Nextcloud) writes it.
 */
class NextcloudWaiting(private val values: KeyValues, private val box: SecretBox) {
    /** What was found waiting; [id] is the wait's own, [draining] when it was stopped or replaced. */
    sealed interface Found {
        val id: String
        val draining: Boolean

        /**
         * A wait to pick up, until [until] on the wall clock; [unsure] when an ask went unanswered,
         * so a grant may have been handed over and lost on the way.
         */
        class Resumable(
            override val id: String,
            val started: NextcloudLoginFlow.Started,
            val until: Long,
            override val draining: Boolean = false,
            val unsure: Boolean = false,
        ) : Found

        /**
         * A wait that cannot be picked up: its token cannot be opened, or was used for an app
         * password the launcher did not keep before it closed. Access may have been granted with
         * no one holding the app password; [server] is where, when it can still be read.
         */
        class Lost(override val id: String, val server: String?, override val draining: Boolean = false) : Found
    }

    // [until] is wall-clock time: time since boot starts again after a restart. A token the key
    // store could not seal is kept as missing, so the next start still says a sign-in was lost.
    @Serializable
    private data class Stored(
        val server: String,
        val page: String,
        val token: String? = null,
        val until: Long,
        val id: String = FIRST,
        val draining: Boolean = false,
        val collected: Boolean = false,
        val unsure: Boolean = false,
    )

    /** [started]'s token sealed, for [save]; null when the key store cannot seal it. Key store work: off the main thread. */
    fun seal(started: NextcloudLoginFlow.Started): String? = try {
        box.seal(started.token)
    } catch (e: Exception) {
        null
    }

    /** Keeps [started] as wait [id], current, until [until], with its token already sealed by [seal]. */
    fun save(id: String, started: NextcloudLoginFlow.Started, token: String?, until: Long) {
        write(stored().filterNot { it.id == id } + Stored(started.server.toString(), started.login, token, until, id))
    }

    /** Seals and keeps [started] in one go; for tests and callers with nothing to race. */
    fun save(started: NextcloudLoginFlow.Started, until: Long, id: String = FIRST) = save(id, started, seal(started), until)

    /** Wait [id] was stopped or replaced: it is still asked, silently, until its time is up. */
    fun drain(id: String) = change(id) { it.copy(draining = true) }

    /** An ask for wait [id] went unanswered: the server may have handed its app password over then. */
    fun unsure(id: String) = change(id) { it.copy(unsure = true) }

    /** Wait [id]'s app password was handed over, which uses its token up; kept until that app password is. */
    fun collected(id: String) = change(id) { it.copy(collected = true) }

    /** Lets go of wait [id] alone. */
    fun clear(id: String) {
        val text = values.get(KEY) ?: return
        // Unreadable, nothing can be told apart, so all of it goes.
        if (parse(text) == null) values.put(KEY, null) else write(stored().filterNot { it.id == id })
    }

    /** The waits kept when the launcher last ran. Off the main thread. */
    fun read(): List<Found> {
        val text = values.get(KEY) ?: return emptyList()
        val all = parse(text) ?: return listOf(Found.Lost(FIRST, null))
        return all.map { stored ->
            val server = stored.server.toHttpUrlOrNull()
            val token = stored.token?.takeUnless { stored.collected }?.let(box::open)
            when {
                server == null -> Found.Lost(stored.id, null, stored.draining)
                token == null -> Found.Lost(stored.id, server.toString(), stored.draining)
                else -> Found.Resumable(stored.id, NextcloudLoginFlow.Started(server, stored.page, token), stored.until, stored.draining, stored.unsure)
            }
        }
    }

    private fun change(id: String, how: (Stored) -> Stored) = write(stored().map { if (it.id == id) how(it) else it })

    private fun stored(): List<Stored> = values.get(KEY)?.let(::parse).orEmpty()

    private fun write(all: List<Stored>) = values.put(KEY, if (all.isEmpty()) null else json.encodeToString(serializer, all))

    // A list of waits; an earlier build kept one wait alone, read as a list of one.
    private fun parse(text: String): List<Stored>? = try {
        json.decodeFromString(serializer, text)
    } catch (e: Exception) {
        try {
            listOf(json.decodeFromString(Stored.serializer(), text))
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        /** In the sign-ins file, beside the account; left out of the export, as the tokens are these sign-ins' alone. */
        const val KEY = "nextcloud.waiting"
        private const val FIRST = "0"
        private val json = Json { ignoreUnknownKeys = true }
        private val serializer = ListSerializer(Stored.serializer())
    }
}
