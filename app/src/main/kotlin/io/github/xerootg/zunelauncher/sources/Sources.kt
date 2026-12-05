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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.security.SecureRandom

/**
 * Every place music comes from: the phone itself and one source per saved account. Screens
 * read [library], which merges them all; settings add and remove accounts here, and each
 * change rebuilds the list of sources, which tells the library to ask again.
 */
class Sources(private val local: MediaSource, private val store: AccountStore, private val http: OkHttpClient) {
    private val built = HashMap<String, Pair<Account, SubsonicSource>>()
    private val entries = MutableStateFlow(listOf(LabelledSource(local, LOCAL_LABEL)))

    /** All sources as one; what the music screens and the player use. */
    val library = CombinedSource(entries)

    val accounts: StateFlow<List<Account>> = store.accounts

    init {
        rebuild()
    }

    /** The source for [account], if it is still saved; for showing how it is doing. */
    fun sourceOf(account: Account): MediaSource? = synchronized(built) { built[account.id]?.second }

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
                store.save(account, SubsonicClient.json.encodeToString(SubsonicAuth.serializer(), result.auth))
                synchronized(built) { built.remove(account.id) }
                rebuild()
                null
            }
        }
    }

    /** Signs out of the account: forgets it and its sign-in on this phone. */
    fun remove(id: String) {
        store.remove(id)
        synchronized(built) { built.remove(id) }
        rebuild()
    }

    /** Asks servers that were in trouble, or not asked for a while, again; call when the app comes back. */
    fun refresh() {
        synchronized(built) { built.values.map { it.second } }.forEach(SubsonicSource::refresh)
    }

    private fun rebuild() {
        val servers = synchronized(built) {
            val accounts = store.accounts.value
            built.keys.retainAll(accounts.mapTo(HashSet()) { it.id })
            accounts.mapNotNull { account ->
                val kept = built[account.id]?.takeIf { it.first == account }?.second
                (kept ?: create(account))?.also { built[account.id] = account to it }?.let { LabelledSource(it, account.label) }
            }
        }
        entries.value = listOf(LabelledSource(local, LOCAL_LABEL)) + servers
    }

    private fun create(account: Account): SubsonicSource? {
        if (account.kind != Account.SUBSONIC) return null
        val base = account.address.toHttpUrlOrNull() ?: return null
        // A sign-in that cannot be opened or read leaves the source signed out, not broken.
        val auth = store.secret(account.id)?.let {
            try {
                SubsonicClient.json.decodeFromString(SubsonicAuth.serializer(), it)
            } catch (e: Exception) {
                null
            }
        }
        return SubsonicSource(account.id, SubsonicClient(http, base, auth)) { Log.w("SubsonicSource", it) }
    }

    companion object {
        const val LOCAL_LABEL = "this phone"

        /** A new account's id, which is also its source name: no colons, unique enough for one phone. */
        fun newId(kind: String, random: SecureRandom = SecureRandom()): String =
            kind + "-" + SubsonicAuth.hex(ByteArray(4).also(random::nextBytes))
    }
}
