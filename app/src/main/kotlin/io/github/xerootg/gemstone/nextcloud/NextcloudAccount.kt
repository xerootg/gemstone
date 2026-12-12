package io.github.xerootg.gemstone.nextcloud

import io.github.xerootg.gemstone.sources.KeyValues
import io.github.xerootg.gemstone.sources.SecretBox
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The account as it is stored: one value, written in one go. [appPassword] is sealed by the key
 * store, and missing once the server has turned it down, while the address stays for signing in
 * again; [keysReset] says it went because this phone's key store could no longer open it, not
 * because of the server. [userId], [displayName] and [version] are what the server last said,
 * blank until read. [wait] is the id of the sign-in's wait it came from, so that wait, still found
 * beside it after a restart, is known to be kept.
 */
@Serializable
private data class StoredAccount(
    val server: String,
    val loginName: String,
    val appPassword: String? = null,
    val userId: String = "",
    val displayName: String = "",
    val version: String = "",
    val keysReset: Boolean = false,
    val wait: String? = null,
)

/**
 * The owner's Nextcloud account, kept beside the other sign-ins: the server, the name signed in
 * with, what the server last said of the user and itself, and the app password, only ever sealed.
 * Nothing here is logged; the app password is opened only for the call that needs it.
 */
class NextcloudAccount(private val values: KeyValues, private val box: SecretBox) {
    /** How the account stands, for the screens. */
    sealed interface State {
        /** No account, or one the server turned down ([server] kept to sign in again, [line] saying why). */
        data class SignedOut(val server: String? = null, val line: String? = null) : State

        /** Signed in; [displayName] and [version] are blank until the server has been read. */
        data class SignedIn(val server: String, val loginName: String, val displayName: String, val version: String) : State
    }

    @Volatile
    private var stored: StoredAccount? = read()

    private val _state = MutableStateFlow(stateOf(stored))
    val state: StateFlow<State> = _state

    /** The sign-in, opened; null when signed out, or when it cannot be opened (the key store was reset). */
    fun login(): NextcloudLogin? {
        val now = stored ?: return null
        val server = now.server.toHttpUrlOrNull() ?: return null
        val password = now.appPassword?.let(box::open) ?: return null
        return NextcloudLogin(server, now.loginName, password)
    }

    /**
     * The id the user's files are kept under, as the server gave it; null until the account has
     * been read, as the name signed in with may be an email address, which is not where the files are.
     */
    fun userId(): String? = stored?.userId?.ifBlank { null }

    /** A sign-in with its app password sealed, ready for [save]; opaque, so nothing but this class reads it. */
    class Sealed internal constructor(internal val server: String, internal val loginName: String, internal val appPassword: String)

    /** Seals [login]'s app password: the slow part of keeping a sign-in, done apart so no lock waits on it. */
    fun seal(login: NextcloudLogin) = Sealed(login.server.toString(), login.loginName, box.seal(login.appPassword))

    /** The sign-in kept, its app password still sealed; null when signed out or the app password is gone. */
    fun sealed(): Sealed? = stored?.let { now -> now.appPassword?.let { Sealed(now.server, now.loginName, it) } }

    /** Keeps a new sign-in, sealed, in place of anything kept before. */
    fun save(login: NextcloudLogin) = save(seal(login))

    /** Keeps a sign-in already sealed, in place of anything kept before; granted for wait [wait], if given. */
    @Synchronized
    fun save(sealed: Sealed, wait: String? = null) = write(StoredAccount(sealed.server, sealed.loginName, sealed.appPassword, wait = wait))

    /** Whether the sign-in kept was granted for wait [id]. */
    fun cameFrom(id: String): Boolean = stored?.let { it.appPassword != null && it.wait == id } == true

    /** Keeps what the server said of [read]'s user and itself, while [read] is still the sign-in kept. */
    @Synchronized
    fun described(read: Sealed, user: NextcloudUser, capabilities: NextcloudCapabilities) {
        val now = stored ?: return
        if (isKept(read)) write(now.copy(userId = user.id, displayName = user.displayName, version = capabilities.version))
    }

    /**
     * The server turned [ended] down: the app password goes and the account waits for a new
     * sign-in. One saved meanwhile stays. True when [ended] was the sign-in kept.
     */
    @Synchronized
    fun expire(ended: Sealed): Boolean {
        val now = stored ?: return false
        if (!isKept(ended)) return false
        write(now.copy(appPassword = null))
        return true
    }

    /** The same, for a sign-in in hand. */
    @Synchronized
    fun expire(ended: NextcloudLogin): Boolean = login() == ended && sealed()?.let(::expire) == true

    /**
     * [kept]'s app password, found unopenable (the key store was reset), goes while it is still
     * the one kept, so the page says to sign in again.
     */
    @Synchronized
    fun dropUnopenable(kept: Sealed) {
        val now = stored ?: return
        if (isKept(kept)) write(now.copy(appPassword = null, keysReset = true))
    }

    /**
     * Runs [then] while [server] and [loginName] are still the account signed in, so no sign-in
     * or sign-out can come between the check and what [then] does. False, and [then] not run,
     * once they are not.
     */
    @Synchronized
    fun whileSignedInAs(server: String, loginName: String, then: () -> Unit): Boolean {
        val now = stored ?: return false
        if (now.appPassword == null || now.server != server || now.loginName != loginName) return false
        then()
        return true
    }

    /** Whether [sealed] is the sign-in kept: the same sealed app password, so no key store work. */
    fun isKept(sealed: Sealed): Boolean = stored?.appPassword != null && stored?.appPassword == sealed.appPassword

    /** Forgets the account and its app password. */
    @Synchronized
    fun forget() = write(null)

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
        account.appPassword == null -> State.SignedOut(account.server, if (account.keysReset) KEYS_RESET else SIGN_IN_AGAIN)
        else -> State.SignedIn(account.server, account.loginName, account.displayName, account.version)
    }

    companion object {
        /** The account as one plain value in the sign-ins file, its app password sealed inside it under [PASSWORD_FIELD]. */
        const val KEY = "nextcloud.account"
        const val PASSWORD_FIELD = "appPassword"

        const val SIGN_IN_AGAIN = "nextcloud no longer takes this phone's app password: sign in again"
        const val KEYS_RESET = "this phone's key store was reset, so the app password kept here cannot be opened: sign in again"
        private val json = Json { ignoreUnknownKeys = true }
    }
}
