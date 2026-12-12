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
 * again. [userId], [displayName] and [version] are what the server last said, blank until read.
 */
@Serializable
private data class StoredAccount(
    val server: String,
    val loginName: String,
    val appPassword: String? = null,
    val userId: String = "",
    val displayName: String = "",
    val version: String = "",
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

    /** The id the user's files are kept under: the server's own once read, until then the name signed in with. */
    fun userId(): String? = stored?.let { it.userId.ifBlank { it.loginName } }

    /** Keeps a new sign-in, sealed, in place of anything kept before. */
    @Synchronized
    fun save(login: NextcloudLogin) = write(StoredAccount(login.server.toString(), login.loginName, box.seal(login.appPassword)))

    /** Keeps what the server said of [login]'s user and itself, while [login] is still the sign-in kept. */
    @Synchronized
    fun described(login: NextcloudLogin, user: NextcloudUser, capabilities: NextcloudCapabilities) {
        val now = stored ?: return
        if (login() == login) write(now.copy(userId = user.id, displayName = user.displayName, version = capabilities.version))
    }

    /** The server turned [ended] down: the app password goes and the account waits for a new sign-in. One saved meanwhile stays. */
    @Synchronized
    fun expire(ended: NextcloudLogin) {
        val now = stored ?: return
        if (login() == ended) write(now.copy(appPassword = null))
    }

    /** An app password kept that can no longer be opened (the key store was reset) goes, so the page says to sign in again. */
    @Synchronized
    fun dropUnopenable() {
        val now = stored ?: return
        if (now.appPassword != null && login() == null) write(now.copy(appPassword = null))
    }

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
        account.appPassword == null -> State.SignedOut(account.server, SIGN_IN_AGAIN)
        else -> State.SignedIn(account.server, account.loginName, account.displayName, account.version)
    }

    companion object {
        /** The account as one plain value in the sign-ins file, its app password sealed inside it under [PASSWORD_FIELD]. */
        const val KEY = "nextcloud.account"
        const val PASSWORD_FIELD = "appPassword"

        const val SIGN_IN_AGAIN = "nextcloud no longer takes this phone's app password: sign in again"
        private val json = Json { ignoreUnknownKeys = true }
    }
}
