package io.github.xerootg.zunelauncher.sources

import android.util.Log
import io.github.xerootg.zunelauncher.media.CombinedSource
import io.github.xerootg.zunelauncher.media.LabelledSource
import io.github.xerootg.zunelauncher.media.MediaSource
import io.github.xerootg.zunelauncher.sources.subsonic.SubsonicAuth
import io.github.xerootg.zunelauncher.sources.subsonic.SubsonicClient
import io.github.xerootg.zunelauncher.sources.subsonic.SignIn
import io.github.xerootg.zunelauncher.sources.subsonic.SubsonicSignIn
import io.github.xerootg.zunelauncher.sources.subsonic.SubsonicSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.security.SecureRandom

/**
 * Every place music comes from: the phone itself and one source per saved account. Screens
 * read [library], which merges them all; settings add and remove accounts here, and each
 * change rebuilds the list of sources, which tells the library to ask again. Each kind of
 * account has one entry in [makers]; nothing else here knows what kind of server it talks to.
 *
 * Opening a saved sign-in reads the phone's key store, which can be slow, so the servers are
 * built off the main thread: the phone's own music is there at once and the servers join it.
 */
class Sources(private val local: MediaSource, private val store: AccountStore, private val http: OkHttpClient) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // How to make a source for each kind of account, from the account and its opened sign-in.
    private val makers: Map<String, (Account, String?) -> ServerSource?> = mapOf(
        Account.SUBSONIC to ::subsonic,
    )

    // The account each source was made for, so a changed account gets a new source.
    private val built = HashMap<String, Pair<Account, ServerSource>>()
    private val entries = MutableStateFlow(listOf(LabelledSource(local, LOCAL_LABEL)))
    private val _servers = MutableStateFlow<Map<String, ServerSource>>(emptyMap())

    /** All sources as one; what the music screens and the player use. */
    val library = CombinedSource(entries)

    val accounts: StateFlow<List<Account>> = store.accounts

    /** Each saved account's source by account id, for showing how it is doing. */
    val servers: StateFlow<Map<String, ServerSource>> = _servers

    /**
     * Goes up when covers may have changed, so remembered ones are dropped: the phone's music
     * changing, or an account signing in or out. A server recovering does not count.
     */
    val coversChanged: Flow<Unit> = merge(local.revision.drop(1), store.accounts.drop(1)).map { }

    init {
        scope.launch { rebuild() }
    }

    /**
     * Signs in to a Subsonic server and, when that works, saves the account (replacing the one
     * with [id], or adding a new one) with only what the sign-in proved: a token, a key, or the
     * password where the server takes nothing else. Null when it worked, otherwise the one line
     * that says why not. [secret] is not kept anywhere else.
     */
    suspend fun signInSubsonic(id: String?, address: String, user: String, secret: String, useKey: Boolean): String? {
        return when (val result = SubsonicSignIn.signIn(http, address, user, secret, useKey)) {
            is SignIn.Refused -> result.line
            is SignIn.Done -> withContext(Dispatchers.IO) {
                val accountId = id ?: newId(Account.SUBSONIC)
                // Two servers that call themselves the same need telling apart.
                val taken = store.accounts.value.any { it.id != accountId && it.label == result.label }
                val label = if (taken) "${result.label} (${result.address.host})" else result.label
                val account = Account(accountId, Account.SUBSONIC, result.address.toString(), user, label)
                try {
                    store.save(account, SubsonicClient.json.encodeToString(SubsonicAuth.serializer(), result.auth))
                } catch (e: Exception) {
                    // The key store can refuse (locked, reset, or broken on some phones).
                    Log.w(TAG, "cannot seal the sign-in: ${e.javaClass.simpleName}")
                    return@withContext CANNOT_SAVE
                }
                synchronized(built) { built.remove(account.id) }
                rebuild()
                null
            }
        }
    }

    /** Signs out of the account: forgets it and its sign-in on this phone. */
    fun remove(id: String) {
        store.remove(id)
        scope.launch {
            synchronized(built) { built.remove(id) }
            rebuild()
        }
    }

    /** Asks servers that were in trouble, or not asked for a while, again; call when the app comes back. */
    fun refresh() {
        _servers.value.values.forEach(ServerSource::refresh)
    }

    /** Asks every server in trouble again at once; the owner tapped a line saying one is. */
    fun retry() {
        _servers.value.values.forEach(ServerSource::retry)
    }

    // Publishes inside the lock, so two rebuilds racing cannot leave the older list in place.
    private fun rebuild() = synchronized(built) {
        val accounts = store.accounts.value
        built.keys.retainAll(accounts.mapTo(HashSet()) { it.id })
        val servers = accounts.mapNotNull { account ->
            val kept = built[account.id]?.takeIf { it.first == account }?.second
            (kept ?: create(account))?.also { built[account.id] = account to it }?.let { LabelledSource(it, account.label) }
        }
        _servers.value = built.mapValues { it.value.second }
        entries.value = listOf(LabelledSource(local, LOCAL_LABEL)) + servers
    }

    // A sign-in that cannot be opened leaves the source signed out, not missing.
    private fun create(account: Account): ServerSource? = makers[account.kind]?.invoke(account, store.secret(account.id))

    private fun subsonic(account: Account, secret: String?): ServerSource? {
        val base = account.address.toHttpUrlOrNull() ?: return null
        val auth = secret?.let {
            try {
                SubsonicClient.json.decodeFromString(SubsonicAuth.serializer(), it)
            } catch (e: Exception) {
                null
            }
        }
        return SubsonicSource(account.id, SubsonicClient(http, base, auth), warn = { Log.w("SubsonicSource", it) })
    }

    companion object {
        const val LOCAL_LABEL = "this phone"
        const val CANNOT_SAVE = "the sign-in worked, but this phone could not store it safely: try again"
        private const val TAG = "Sources"

        /** A new account's id, which is also its source name: no colons, unique enough for one phone. */
        fun newId(kind: String, random: SecureRandom = SecureRandom()): String =
            kind + "-" + SubsonicAuth.hex(ByteArray(4).also(random::nextBytes))
    }
}
