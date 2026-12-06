package io.github.xerootg.zunelauncher.scrobbling

import io.github.xerootg.zunelauncher.sources.KeyValues
import io.github.xerootg.zunelauncher.sources.SecretBox
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The ListenBrainz account plays go to: the API's root address and the user the token belongs to. */
data class ScrobbleAccount(val address: String, val user: String)

/** Why a server is taken to be turning listens away for good, so sending waits (see [ListenSender]). */
enum class Stuck {
    /** It answered that it has no such call there, or does not allow it. */
    NotTaken,

    /** It turned several single listens in a row down as not valid. */
    Malformed,
}

/**
 * The account as it is stored: one value, written in one go, so a process killed while saving
 * can never leave a new token beside an old address and send it there at the next start.
 * [token] is sealed.
 */
@Serializable
private data class StoredAccount(val address: String, val user: String, val token: String, val refused: Boolean = false)

/**
 * The scrobbling settings. The choices (the master one and one per source) are plain settings in
 * [choices]; the account sits in [account] beside the media servers' sign-ins, its token only
 * sealed by [box], so it shares their place outside backups.
 *
 * Choices are kept by key: [MASTER], [PODCASTS], [AUDIOBOOKS], and [musicKey] of a source's name
 * for each place music comes from. A choice never made reads as its default: on for music, off
 * for podcasts and audiobooks, and on for the master choice (which does nothing until a token is
 * saved).
 */
class ScrobbleSettings(private val choices: KeyValues, private val account: KeyValues, private val box: SecretBox) {
    private val _on = MutableStateFlow(choices.get(MASTER) != OFF)

    /** The master choice: off reports nothing at all, and keeps the token. */
    val on: StateFlow<Boolean> = _on

    private val _picked = MutableStateFlow(readPicked())

    /** The per-source choices the owner made, by key; what is missing is its default. */
    val picked: StateFlow<Map<String, Boolean>> = _picked

    // What is stored under ACCOUNT, kept in memory so the token is never paired with anything else.
    @Volatile
    private var stored: StoredAccount? = readStored()

    private val _account = MutableStateFlow(stored?.let { ScrobbleAccount(it.address, it.user) })

    /** The account plays go to, or null while no token is saved. */
    val signedIn: StateFlow<ScrobbleAccount?> = _account

    private val _refused = MutableStateFlow(stored?.refused == true)

    /** Whether the service turned the saved token down: nothing is sent until a token is saved again. */
    val refused: StateFlow<Boolean> = _refused

    private val _stuck = MutableStateFlow<Stuck?>(null)

    /**
     * Why the server keeps turning listens away for a reason sending again would not fix (see
     * [ListenSender]), or null while it does not: sending waits, keeping the queue, until a token
     * or address is saved again or the launcher starts afresh. Not stored, so a server put right
     * is tried again next time.
     */
    val stuck: StateFlow<Stuck?> = _stuck

    /**
     * The server at [sentWith]'s account turned listens away for [why]. Left alone when another
     * account or token was saved meanwhile: a late answer from the old server must not hold up
     * the new one.
     */
    @Synchronized
    fun stick(why: Stuck, sentWith: Pair<ScrobbleAccount, String>) {
        if (_account.value != sentWith.first || token() != sentWith.second) return
        _stuck.value = why
    }

    private val _unreadable = MutableStateFlow(false)

    /**
     * Whether the saved token could not be opened when last read (the phone's key store was
     * reset): nothing is sent until a token is saved again. Known only once something has
     * tried; see [credentials].
     */
    val unreadable: StateFlow<Boolean> = _unreadable

    // The choices have a lock of their own: a tap on the main thread must never wait behind the
    // key store work done under the object's lock while a batch is being sent.
    private val choosing = Any()

    /** Whether a play from [source] of [kind] is reported at all: the master choice, a saved token, and the source's own choice. */
    fun reports(source: String, kind: Reported): Boolean = _on.value && _account.value != null && isOn(keyOf(source, kind))

    /** Whether the choice under [key] is on, its default when never made. */
    fun isOn(key: String): Boolean = _picked.value[key] ?: (key != PODCASTS && key != AUDIOBOOKS)

    // The keys made so far are listed under KEYS, as the stored values cannot be walked. A
    // removed server's choice is left behind on purpose: account ids are never given out again,
    // so it can match nothing, and it costs a few bytes.
    fun choose(key: String, value: Boolean) = synchronized(choosing) {
        choices.put(key, if (value) ON else OFF)
        val next = _picked.value + (key to value)
        choices.put(KEYS, next.keys.sorted().joinToString("\n"))
        _picked.value = next
    }

    fun chooseOn(value: Boolean) = synchronized(choosing) {
        choices.put(MASTER, if (value) ON else OFF)
        _on.value = value
    }

    /**
     * The account and its token, opened, read together: a token saved for another server
     * meanwhile can never be sent to this one. Null when there is no account or its token cannot
     * be opened, which [unreadable] then says. Does key store work: never on the main thread.
     */
    @Synchronized
    fun credentials(): Pair<ScrobbleAccount, String>? {
        val signedIn = _account.value ?: return null
        val token = token()
        _unreadable.value = token == null
        return token?.let { signedIn to it }
    }

    /** The saved token, opened; held only as long as a call needs it. Null when none, or it cannot be opened. */
    fun token(): String? = stored?.token?.let(box::open)

    /** Saves a token the service accepted for [user], sealed, and lets sending start again. */
    @Synchronized
    fun save(address: String, user: String, token: String) {
        write(StoredAccount(address, user, box.seal(token)))
        _refused.value = false
        _stuck.value = null
        _unreadable.value = false
        _account.value = ScrobbleAccount(address, user)
    }

    /**
     * The service turned down the token in [sentWith]: stop sending until a token is saved again.
     * An account or token saved meanwhile is left alone, even one with the same token for
     * another address.
     */
    @Synchronized
    fun refuse(sentWith: Pair<ScrobbleAccount, String>) {
        if (_account.value != sentWith.first || token() != sentWith.second) return
        stored?.let { write(it.copy(refused = true)) }
        _refused.value = true
    }

    /** Forgets the account and its token. */
    @Synchronized
    fun forget() {
        write(null)
        _refused.value = false
        _stuck.value = null
        _unreadable.value = false
        _account.value = null
    }

    private fun write(next: StoredAccount?) {
        account.put(ACCOUNT, next?.let { json.encodeToString(StoredAccount.serializer(), it) })
        stored = next
    }

    // The account as one value. One saved as separate values by an earlier version is read once
    // and written back as one, then the separate values go; a value that cannot be read is no
    // account, as a token that cannot be opened is.
    private fun readStored(): StoredAccount? {
        account.get(ACCOUNT)?.let {
            // A process killed while the separate values were going leaves some behind; they go
            // now, or forgetting the account would leave them to bring it back at the next start.
            dropOld()
            return try {
                json.decodeFromString(StoredAccount.serializer(), it)
            } catch (e: Exception) {
                null
            }
        }
        val old = account.get(OLD_TOKEN)?.let {
            StoredAccount(account.get(OLD_ADDRESS) ?: DEFAULT_ADDRESS, account.get(OLD_USER).orEmpty(), it, account.get(OLD_REFUSED) == ON)
        } ?: return null
        // Written as one before the old values go, so a process killed in between still finds it.
        write(old)
        dropOld()
        return old
    }

    private fun dropOld() = OLD.filter { account.get(it) != null }.forEach { account.put(it, null) }

    private fun readPicked(): Map<String, Boolean> = choices.get(KEYS).orEmpty().split('\n').filter { it.isNotEmpty() }
        .mapNotNull { key -> choices.get(key)?.let { key to (it == ON) } }.toMap()

    companion object {
        const val MASTER = "scrobble.on"
        const val PODCASTS = "scrobble.podcasts"
        const val AUDIOBOOKS = "scrobble.audiobooks"
        private const val KEYS = "scrobble.keys"
        /** The account as one plain value, its token sealed inside it under [TOKEN_FIELD]. */
        internal const val ACCOUNT = "scrobble.account"
        internal const val TOKEN_FIELD = "token"

        // The account as an earlier version kept it, one value apiece; only ever read once.
        internal const val OLD_TOKEN = "scrobble.token"
        private const val OLD_ADDRESS = "scrobble.address"
        private const val OLD_USER = "scrobble.user"
        private const val OLD_REFUSED = "scrobble.refused"
        private val OLD = listOf(OLD_TOKEN, OLD_ADDRESS, OLD_USER, OLD_REFUSED)
        private const val ON = "on"
        private const val OFF = "off"
        private val json = Json { ignoreUnknownKeys = true }

        /** The public service's API. */
        const val DEFAULT_ADDRESS = "https://api.listenbrainz.org/"

        /** The choice for music from the source named [source]. */
        fun musicKey(source: String) = "scrobble.source.$source"

        /** The choice that decides whether a play of [kind] from [source] is reported. */
        fun keyOf(source: String, kind: Reported) = when (kind) {
            Reported.Music -> musicKey(source)
            Reported.Podcast -> PODCASTS
            Reported.Audiobook -> AUDIOBOOKS
        }
    }
}
