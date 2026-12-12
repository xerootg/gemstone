package io.github.xerootg.gemstone.sources

import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.xerootg.gemstone.media.SourceTrouble
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * One signed-in server. Nothing secret lives here: the address, user name and name to show are
 * kept in plain preferences, and the sign-in itself only sealed, beside it (see [AccountStore]).
 * [id] is also the source name in every media id from this account, so it never changes.
 * [device] is the name this phone goes by on a sync server, for the kinds that ask for one.
 * A Home Assistant server may also have a [homeAddress] on the home network, asked along with [address], and
 * the [homeWifi] networks that address is tried on (none named means any).
 */
@Serializable
data class Account(
    val id: String,
    val kind: String,
    val address: String,
    val user: String,
    val label: String,
    val device: String = "",
    val homeAddress: String = "",
    val homeWifi: List<String> = emptyList(),
) {
    /** One line about the account for a list: who on which server, and any trouble. */
    fun summary(trouble: SourceTrouble?): String {
        // An account signed in with a key may have no user name.
        val where = listOf(user, address.toHttpUrlOrNull()?.host ?: address).filter { it.isNotBlank() }.joinToString(" · ")
        return if (trouble == null) where else "$where · ${troubleLine(trouble)}"
    }

    companion object {
        const val SUBSONIC = "subsonic"
        const val JELLYFIN = "jellyfin"
        const val AUDIOBOOKSHELF = "audiobookshelf"
        const val GPODDER = "gpodder"

        /** A Home Assistant server, for the automation page; it adds nothing to the media library. */
        const val HOME_ASSISTANT = "homeassistant"

        /** An Immich server, for the pictures page; it lists no music or video. */
        const val IMMICH = "immich"
    }
}

/** Where accounts are written; preferences on the phone, a map in tests. */
interface KeyValues {
    fun get(key: String): String?

    /** Writes [value], or removes the key when it is null. */
    fun put(key: String, value: String?)
}

/**
 * Preferences as [KeyValues]. Writes are handed to the disk in the background unless [durable],
 * when each write is on disk before it returns: for records whose loss on an abrupt close would
 * lose a one-use credential. Durable writes block, so they are made off the main thread.
 */
class PreferenceValues(private val prefs: SharedPreferences, private val durable: Boolean = false) : KeyValues {
    override fun get(key: String): String? = prefs.getString(key, null)

    override fun put(key: String, value: String?) = prefs.edit(commit = durable) { if (value == null) remove(key) else putString(key, value) }
}

/** Seals and opens secrets with a key the app cannot read out; see KeystoreSecretBox. */
interface SecretBox {
    fun seal(plain: String): String

    /** Null when the sealed text cannot be opened, as after the phone's key store was reset. */
    fun open(sealed: String): String?
}

/**
 * The accounts and their sealed sign-ins. A sign-in that cannot be opened again reads as no
 * sign-in, which the source reports as signed out rather than failing.
 */
class AccountStore(private val values: KeyValues, private val box: SecretBox) {
    private val _accounts = MutableStateFlow(read())
    val accounts: StateFlow<List<Account>> = _accounts

    /** The sign-in saved for [id], opened; held only as long as the caller needs it. */
    fun secret(id: String): String? = values.get(SECRET + id)?.let(box::open)

    /** Adds [account], or replaces the one with its id, with [secret] sealed beside it. */
    @Synchronized
    fun save(account: Account, secret: String) {
        values.put(SECRET + account.id, box.seal(secret))
        write(_accounts.value.filter { it.id != account.id } + account)
    }

    /**
     * Seals [secret] again for the saved account [id] in place of [replacing], leaving the
     * account itself alone: a server that renews its tokens hands out a new one now and then,
     * and nothing the screens show has changed. Does nothing once the account is gone, or once
     * its sign-in is no longer [replacing]: a fresh sign-in saved meanwhile must not be written
     * over by the source it replaced, renewing the old pair a moment too late.
     */
    @Synchronized
    fun reseal(id: String, replacing: String, secret: String) {
        if (_accounts.value.any { it.id == id } && secret(id) == replacing) values.put(SECRET + id, box.seal(secret))
    }

    /** Forgets the account and its sign-in. */
    @Synchronized
    fun remove(id: String) {
        values.put(SECRET + id, null)
        write(_accounts.value.filter { it.id != id })
    }

    private fun read(): List<Account> = values.get(LIST)?.let {
        try {
            json.decodeFromString(ListSerializer(Account.serializer()), it)
        } catch (e: Exception) {
            emptyList()
        }
    }.orEmpty()

    private fun write(accounts: List<Account>) {
        values.put(LIST, json.encodeToString(ListSerializer(Account.serializer()), accounts))
        _accounts.value = accounts
    }

    internal companion object {
        /** The plain list of accounts. */
        const val LIST = "accounts"

        /** Each account's sealed sign-in is kept under this and its id. */
        const val SECRET = "secret:"
        private val json = Json { ignoreUnknownKeys = true }
    }
}
