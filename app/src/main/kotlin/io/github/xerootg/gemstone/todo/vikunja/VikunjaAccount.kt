package io.github.xerootg.gemstone.todo.vikunja

import io.github.xerootg.gemstone.sources.KeyValues
import io.github.xerootg.gemstone.sources.SecretBox
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A session: the JWT the API is called with, and on newer servers the refresh token that renews it. */
@Serializable
data class VikunjaSession(val jwt: String, val refresh: String? = null)

/**
 * The account as it is stored: one value, written in one go. [session] is the [VikunjaSession]
 * sealed by the key store, and missing once the server has signed the owner out, while the
 * address stays for signing in again. [project] is where new tasks go, 0 for the owner's default
 * project in Vikunja. [userId] is the server's number for the user, 0 when not known.
 */
@Serializable
private data class StoredAccount(
    val server: String,
    val frontend: String,
    val user: String = "",
    val via: String = "",
    val project: Long = 0,
    val session: String? = null,
    val userId: Long = 0,
)

/**
 * The owner's Vikunja account, kept beside the other sign-ins: the server, who signed in and
 * through what, the project picked for new tasks, and the session, only ever sealed. Nothing here
 * is logged; the session is opened only for the call that needs it.
 */
class VikunjaAccount(private val values: KeyValues, private val box: SecretBox) {
    /** How the account stands, for the screens. */
    sealed interface State {
        /** No account, or one the server signed out of ([server] kept to sign in again, [line] saying why). */
        data class SignedOut(val server: String? = null, val line: String? = null) : State

        data class SignedIn(val server: String, val frontend: String, val user: String, val via: String, val project: Long) : State
    }

    @Volatile
    private var stored: StoredAccount? = read()

    private val _state = MutableStateFlow(stateOf(stored))
    val state: StateFlow<State> = _state

    /** The server's address and its web pages', while there is an account at all. */
    fun addresses(): Pair<String, String>? = stored?.let { it.server to it.frontend }

    /** The server and the server's number for the user, so what was read for one user is never shown to another; null when not known. */
    fun owner(): Pair<String, Long>? = stored?.takeIf { it.userId != 0L }?.let { it.server to it.userId }

    /** The session, opened; null when signed out, or when it cannot be opened (the key store was reset). */
    fun session(): VikunjaSession? = stored?.session?.let(box::open)?.let {
        try {
            json.decodeFromString(VikunjaSession.serializer(), it)
        } catch (e: Exception) {
            null
        }
    }

    /** Keeps a new sign-in, sealed, in place of anything kept before but the project picked on the same server. */
    @Synchronized
    fun save(server: String, frontend: String, user: String, via: String, session: VikunjaSession, userId: Long = 0) {
        val project = stored?.takeIf { it.server == server && it.userId == userId }?.project ?: 0
        write(StoredAccount(server, frontend, user, via, project, seal(session), userId))
    }

    /**
     * Seals [next] in place of [replacing]: a renewal. Does nothing once the session is no longer
     * [replacing], so a renewal finishing late never writes over a fresh sign-in or a sign-out.
     */
    @Synchronized
    fun renewed(replacing: VikunjaSession, next: VikunjaSession) {
        val now = stored ?: return
        if (session() == replacing) write(now.copy(session = seal(next)))
    }

    /** The server turned [ended] down: the session goes and the account waits for a new sign-in. A session saved meanwhile stays. */
    @Synchronized
    fun expire(ended: VikunjaSession) {
        val now = stored ?: return
        if (session() == ended) write(now.copy(session = null))
    }

    /**
     * A session kept that can no longer be opened (the key store was reset) goes, so the account
     * says to sign in again instead of showing a sign-in that cannot be used. Only checked when a
     * call needs the session, as opening it touches the key store.
     */
    @Synchronized
    fun dropUnopenable() {
        val now = stored ?: return
        if (now.session != null && session() == null) write(now.copy(session = null))
    }

    /** New tasks go to [project], or to the default project in Vikunja when 0. */
    @Synchronized
    fun chooseProject(project: Long) {
        stored?.let { write(it.copy(project = project)) }
    }

    /** Forgets the account and its session. */
    @Synchronized
    fun forget() = write(null)

    private fun seal(session: VikunjaSession) = box.seal(json.encodeToString(VikunjaSession.serializer(), session))

    private fun write(next: StoredAccount?) {
        values.put(KEY, next?.let { json.encodeToString(StoredAccount.serializer(), it) })
        stored = next
        _state.value = stateOf(next)
    }

    private fun read(): StoredAccount? = values.get(KEY)?.let {
        try {
            json.decodeFromString(StoredAccount.serializer(), it)
        } catch (e: Exception) {
            null
        }
    }

    private fun stateOf(account: StoredAccount?): State = when {
        account == null -> State.SignedOut()
        account.session == null -> State.SignedOut(account.server, SIGN_IN_AGAIN)
        else -> State.SignedIn(account.server, account.frontend, account.user, account.via, account.project)
    }

    companion object {
        /** The account as one plain value in the sign-ins file, its session sealed inside it under [SESSION_FIELD]. */
        const val KEY = "vikunja.account"
        const val SESSION_FIELD = "session"

        const val SIGN_IN_AGAIN = "vikunja signed you out: sign in again in settings, under accounts"
        private val json = Json { ignoreUnknownKeys = true }
    }
}
