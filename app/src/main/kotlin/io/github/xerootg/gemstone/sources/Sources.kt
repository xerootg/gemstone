package io.github.xerootg.gemstone.sources

import android.util.Log
import io.github.xerootg.gemstone.media.CombinedSource
import io.github.xerootg.gemstone.media.LabelledSource
import io.github.xerootg.gemstone.media.MarketProvider
import io.github.xerootg.gemstone.media.MediaSource
import io.github.xerootg.gemstone.media.Shelf
import io.github.xerootg.gemstone.sources.audiobookshelf.AbsAuth
import io.github.xerootg.gemstone.sources.audiobookshelf.AbsClient
import io.github.xerootg.gemstone.sources.audiobookshelf.AbsDevice
import io.github.xerootg.gemstone.sources.audiobookshelf.AbsSignIn
import io.github.xerootg.gemstone.sources.audiobookshelf.AbsSignInResult
import io.github.xerootg.gemstone.sources.audiobookshelf.AudiobookshelfSource
import io.github.xerootg.gemstone.sources.feeds.FeedSource
import io.github.xerootg.gemstone.sources.gpodder.GpodderAuth
import io.github.xerootg.gemstone.sources.gpodder.GpodderClient
import io.github.xerootg.gemstone.sources.gpodder.GpodderSignIn
import io.github.xerootg.gemstone.sources.gpodder.GpodderSignInResult
import io.github.xerootg.gemstone.sources.gpodder.GpodderSource
import io.github.xerootg.gemstone.sources.gpodder.NextcloudPodcasts
import io.github.xerootg.gemstone.sources.immich.ImmichClient
import io.github.xerootg.gemstone.sources.immich.ImmichSignIn
import io.github.xerootg.gemstone.sources.immich.ImmichSignInResult
import io.github.xerootg.gemstone.sources.immich.ImmichSource
import io.github.xerootg.gemstone.sources.jellyfin.JellyfinAuth
import io.github.xerootg.gemstone.sources.jellyfin.JellyfinClient
import io.github.xerootg.gemstone.sources.jellyfin.JellyfinClientInfo
import io.github.xerootg.gemstone.sources.jellyfin.JellyfinSignIn
import io.github.xerootg.gemstone.sources.jellyfin.JellyfinSignInResult
import io.github.xerootg.gemstone.sources.jellyfin.JellyfinSource
import io.github.xerootg.gemstone.sources.jellyfin.PhoneCodecs
import io.github.xerootg.gemstone.sources.subsonic.SubsonicAuth
import io.github.xerootg.gemstone.sources.subsonic.SubsonicClient
import io.github.xerootg.gemstone.sources.subsonic.SignIn
import io.github.xerootg.gemstone.sources.subsonic.SubsonicSignIn
import io.github.xerootg.gemstone.sources.subsonic.SubsonicSource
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
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.security.SecureRandom

/**
 * Every place music and video come from: the phone itself, the podcasts subscribed to by feed
 * address ([feeds]), one source per saved account, and the catalogues switched on in settings
 * ([switched]), which join the marketplace after the accounts. Screens
 * read [library], which merges them all; settings add and remove accounts here, and each
 * change rebuilds the list of sources, which tells the library to ask again. Each kind of
 * account has one entry in [makers]; nothing else here knows what kind of server it talks to.
 *
 * Opening a saved sign-in reads the phone's key store, which can be slow, so the servers are
 * built off the main thread: the phone's own music is there at once and the servers join it.
 */
class Sources(
    private val local: MediaSource,
    val feeds: FeedSource,
    private val store: AccountStore,
    http: OkHttpClient,
    private val clientInfo: JellyfinClientInfo,
    /** The catalogues switched on now, for pages that list where music can come from. */
    val switched: StateFlow<List<SwitchedCatalogue>> = MutableStateFlow(emptyList()),
    /** Podcast sync through the Nextcloud account, when the owner chooses it in place of a gpodder account. */
    val nextcloudPodcasts: NextcloudPodcasts? = null,
    /**
     * Gives each server its place in the library: by default itself; offline listening wraps it
     * so its lists show what is kept while it cannot be reached. A catalogue keeps no lists of
     * the owner's, so it stands as itself. A wrapper that is [AutoCloseable] is closed once its
     * source leaves the library.
     */
    private val inLibrary: (MediaSource) -> MediaSource = { it },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Every server's sign-ins and calls follow redirects with their sign-in only on the same server;
    // a client that wants no answer from elsewhere at all narrows this further.
    private val http = http.signInStaysHome()

    // How to make a source for each kind of account, from the account and its opened sign-in.
    private val makers: Map<String, (Account, String?) -> ServerSource?> = mapOf(
        Account.SUBSONIC to ::subsonic,
        Account.JELLYFIN to ::jellyfin,
        Account.AUDIOBOOKSHELF to ::audiobookshelf,
        Account.GPODDER to ::gpodder,
        Account.IMMICH to ::immich,
    )

    // The account each source was made for, so a changed account gets a new source.
    private val built = HashMap<String, Pair<Account, ServerSource>>()

    // The Nextcloud account podcasts sync with, read now so the first build already knows a
    // gpodder account is to wait: one attached even for a moment would start the record over.
    @Volatile
    private var podcastsWith: NextcloudPodcasts.Who? = nextcloudPodcasts?.syncingNow()

    // Its sync account, made with [built] held.
    private var podcastSync: GpodderSource? = null

    // What each source in the library stands as there, made once per source.
    private val placed = HashMap<MediaSource, MediaSource>()
    private val entries = MutableStateFlow(phone())
    private val _servers = MutableStateFlow<Map<String, ServerSource>>(emptyMap())

    /** All sources as one; what the music screens and the player use. The phone keeps the ratings no other source does. */
    val library = CombinedSource(entries, phone = local)

    val accounts: StateFlow<List<Account>> = store.accounts

    /** Each saved account's source by account id, for showing how it is doing. */
    val servers: StateFlow<Map<String, ServerSource>> = _servers

    private val _market = MutableStateFlow<List<MarketProvider>>(emptyList())

    /** What each saved account offers the marketplace, in the accounts' order, under its label, then each switched catalogue. */
    val market: StateFlow<List<MarketProvider>> = _market

    private val _ready = MutableStateFlow(false)

    /**
     * Whether the saved accounts' sources have been built at least once, so a page laid out by
     * what the sources list can wait for that rather than change its layout under the owner.
     */
    val ready: StateFlow<Boolean> = _ready

    /**
     * Goes up when covers may have changed, so remembered ones are dropped: the phone's music
     * changing, an account signing in or out, or a source joining or leaving the library (a
     * catalogue switched on, whose covers were missing while it was off). A server recovering
     * does not count, nor a place in an episode changing.
     */
    val coversChanged: Flow<Unit> = merge(local.revision.drop(1), store.accounts.drop(1), library.names.drop(1)).map { }

    /** The covers that changed one by one, by artwork, so only those remembered are dropped: a podcast feed giving a show or an episode a new picture. */
    val coversReplaced: Flow<Set<String>> = feeds.pictureChanges

    init {
        // Built once at the start, and again whenever a catalogue is switched on or off, so it
        // joins or leaves the library and the marketplace at once.
        scope.launch { switched.collect { rebuild() } }
        nextcloudPodcasts?.let { chosen -> scope.launch { chosen.syncing.collect(::podcastsMoved) } }
    }

    /**
     * Chooses Nextcloud for podcast sync, once its gpodder sync app is found there. Null when
     * chosen, otherwise the one line saying why not, or that it waits for the server to answer.
     */
    suspend fun syncPodcastsWithNextcloud(): String? = nextcloudPodcasts?.choose()

    /**
     * Stops syncing podcasts with Nextcloud, letting go of what was waiting for it; a gpodder
     * account kept beside it takes over.
     */
    fun stopSyncingPodcastsWithNextcloud() {
        val leaving = synchronized(built) { podcastSync }
        nextcloudPodcasts?.drop()
        scope.launch { leaving?.signOut() }
    }

    // Nextcloud started or stopped being the account podcasts sync with: its sync account is made
    // again, and so is every gpodder account, which waits while Nextcloud syncs.
    private fun podcastsMoved(with: NextcloudPodcasts.Who?) {
        synchronized(built) {
            // The first word is what was read at the start, which the first build already used.
            if (with == podcastsWith) return
            podcastsWith = with
            podcastSync?.close()
            podcastSync = null
            store.accounts.value.filter { it.kind == Account.GPODDER }.forEach { forget(it.id) }
        }
        rebuild()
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
            is SignIn.Done -> save(id, Account.SUBSONIC, result.address, user, result.label) {
                SubsonicClient.json.encodeToString(SubsonicAuth.serializer(), result.auth)
            }
        }
    }

    /**
     * Signs in to a Jellyfin server and, when that works, saves the account with the access token
     * the password was exchanged for; the password is not kept anywhere. Signing in again to a
     * saved account keeps its device id, so the server replaces the old session rather than
     * listing a second device. Null when it worked, otherwise the one line that says why not.
     */
    suspend fun signInJellyfin(id: String?, address: String, user: String, password: String): String? {
        val deviceId = withContext(Dispatchers.IO) { id?.let { jellyfinAuth(store.secret(it)) }?.deviceId } ?: newDeviceId()
        return when (val result = JellyfinSignIn.signIn(http, clientInfo, deviceId, address, user, password)) {
            is JellyfinSignInResult.Refused -> result.line
            is JellyfinSignInResult.Done -> save(id, Account.JELLYFIN, result.address, user, result.label) {
                JellyfinClient.json.encodeToString(JellyfinAuth.serializer(), result.auth)
            }
        }
    }

    /**
     * Signs in to an Audiobookshelf server and, when that works, saves the account with the
     * tokens the password was exchanged for, or with the API key; the password is not kept
     * anywhere. Signing in again to a saved account keeps its device id, so the server sees the
     * same phone. Null when it worked, otherwise the one line that says why not.
     */
    suspend fun signInAudiobookshelf(id: String?, address: String, user: String, secret: String, useKey: Boolean): String? {
        val deviceId = withContext(Dispatchers.IO) { id?.let { absAuth(store.secret(it)) }?.deviceId } ?: newDeviceId()
        return when (val result = AbsSignIn.signIn(http, address, user, secret, useKey, deviceId)) {
            is AbsSignInResult.Refused -> result.line
            is AbsSignInResult.Done -> {
                // The sign-in this one replaces, still holding its own tokens.
                val replaced = id?.let { _servers.value[it] }
                save(id, Account.AUDIOBOOKSHELF, result.address, user, result.label) {
                    AbsClient.json.encodeToString(AbsAuth.serializer(), result.auth)
                }.also { refused ->
                    // Its refresh token would otherwise stay live on the server until it runs out.
                    if (refused == null) replaced?.let { scope.launch { it.signOut() } }
                }
            }
        }
    }

    /**
     * Signs in to a gpodder sync server and, when that works, saves the account with the
     * password sealed (the API signs every call with it and has no lasting token to keep
     * instead) and the device name this phone syncs as. One sync account at a time: two would
     * pull the subscriptions two ways. Null when it worked, otherwise the one line that says why not.
     */
    suspend fun signInGpodder(id: String?, address: String, user: String, password: String, deviceName: String): String? {
        if (id == null && store.accounts.value.any { it.kind == Account.GPODDER }) return ONE_SYNC
        return when (val result = GpodderSignIn.signIn(http, address, user, password, deviceName)) {
            is GpodderSignInResult.Refused -> result.line
            is GpodderSignInResult.Done -> save(id, Account.GPODDER, result.address, user, result.label, deviceName.trim()) {
                GpodderClient.json.encodeToString(GpodderAuth.serializer(), result.auth)
            }
        }
    }

    /**
     * Signs in to an Immich server with an API key and, when the server takes it, saves the
     * account with the key sealed. One Immich server at a time, as the pictures page shows one
     * library. Null when it worked, otherwise the one line that says why not.
     */
    suspend fun signInImmich(id: String?, address: String, key: String): String? {
        if (id == null && store.accounts.value.any { it.kind == Account.IMMICH }) return ONE_IMMICH
        return when (val result = ImmichSignIn.signIn(http, address, key)) {
            is ImmichSignInResult.Refused -> result.line
            is ImmichSignInResult.Done -> save(id, Account.IMMICH, result.address, result.user, IMMICH_LABEL) { key.trim() }
        }
    }

    // Saves a proven sign-in as the account [id] (or a new one) and builds its source again.
    private suspend fun save(id: String?, kind: String, address: HttpUrl, user: String, named: String, device: String = "", secret: () -> String): String? =
        withContext(Dispatchers.IO) {
            val accountId = id ?: newId(kind)
            // Two servers that call themselves the same need telling apart.
            val taken = store.accounts.value.any { it.id != accountId && it.label == named }
            val label = if (taken) "$named (${address.host})" else named
            val account = Account(accountId, kind, address.toString(), user, label, device)
            try {
                store.save(account, secret())
            } catch (e: Exception) {
                // The key store can refuse (locked, reset, or broken on some phones).
                Log.w(TAG, "cannot seal the sign-in: ${e.javaClass.simpleName}")
                return@withContext CANNOT_SAVE
            }
            forget(account.id)
            rebuild()
            null
        }

    /** Signs out of the account: forgets it and its sign-in on this phone. */
    fun remove(id: String) {
        val source = _servers.value[id]
        store.remove(id)
        scope.launch {
            forget(id)
            rebuild()
            // After it is gone from the phone, so a slow server does not hold the list up.
            source?.signOut()
        }
    }

    /** Asks servers that were in trouble, or not asked for a while, again; call when the app comes back. */
    fun refresh() {
        _servers.value.values.forEach(ServerSource::refresh)
    }

    /** Asks every server in trouble again at once, and the feeds when none could be read; the owner tapped a line saying something could not be read. */
    fun retry() {
        _servers.value.values.forEach(ServerSource::retry)
        if (feeds.access.value.trouble != null) feeds.freshen(Shelf.Podcasts, force = true)
    }

    // Publishes inside the lock, so two rebuilds racing cannot leave the older list in place.
    private fun rebuild() = synchronized(built) {
        val accounts = store.accounts.value
        val ids = accounts.mapTo(HashSet()) { it.id }
        built.keys.filter { it !in ids }.forEach(::forget)
        val servers = accounts.mapNotNull { account ->
            val kept = built[account.id]?.takeIf { it.first == account }?.second
            if (kept == null) forget(account.id)
            (kept ?: create(account))?.also { built[account.id] = account to it }?.let { LabelledSource(place(it), account.label) }
        }
        val podcasts = podcastsWith?.let { with -> podcastSync ?: nextcloudPodcasts?.source(with, feeds, deviceName(), warn = { Log.w("NextcloudPodcasts", it) }) }
        podcastSync = podcasts
        _servers.value = built.mapValues { it.value.second } + listOfNotNull(podcasts).associateBy { it.name }
        val catalogues = switched.value
        _market.value = accounts.mapNotNull { account -> built[account.id]?.second?.market(account.label) } + catalogues.map { it.provider }
        val syncing = listOfNotNull(podcasts).map { LabelledSource(place(it), NEXTCLOUD_LABEL) }
        entries.value = phone() + servers + syncing + catalogues.map { LabelledSource(it.source, it.label) }
        val there = entries.value.mapTo(HashSet()) { it.source }
        placed.entries.removeAll { (_, stands) -> (stands !in there).also { gone -> if (gone) (stands as? AutoCloseable)?.close() } }
        _ready.value = true
    }

    private fun place(source: MediaSource): MediaSource = placed.getOrPut(source) { inLibrary(source) }

    // Drops the source made for account [id], if any, so the next rebuild makes it afresh.
    private fun forget(id: String) = synchronized(built) { built.remove(id)?.second?.close() }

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

    private fun jellyfin(account: Account, secret: String?): ServerSource? {
        val base = account.address.toHttpUrlOrNull() ?: return null
        val auth = jellyfinAuth(secret)
        // Signed out, there are no calls to make, so the device id only has to be well formed.
        val client = JellyfinClient(http, base, clientInfo, auth?.deviceId ?: newDeviceId(), auth)
        return JellyfinSource(account.id, client, { PhoneCodecs.probed }, warn = { Log.w("JellyfinSource", it) })
    }

    private fun audiobookshelf(account: Account, secret: String?): ServerSource? {
        val base = account.address.toHttpUrlOrNull() ?: return null
        // Each renewed token is sealed away again at once: the server takes a refresh token only once.
        // Only over the sign-in this source holds, so a newer sign-in saved meanwhile stays.
        var holding = secret
        val renewed: (AbsAuth) -> Unit = { auth ->
            try {
                val next = AbsClient.json.encodeToString(AbsAuth.serializer(), auth)
                holding?.let { store.reseal(account.id, it, next) }
                holding = next
            } catch (e: Exception) {
                Log.w(TAG, "cannot seal the renewed sign-in: ${e.javaClass.simpleName}")
            }
        }
        val client = AbsClient(http, base, absAuth(secret), renewed, System::currentTimeMillis)
        return AudiobookshelfSource(account.id, client, AbsDevice(clientInfo.version, clientInfo.device), warn = { Log.w("AudiobookshelfSource", it) })
    }

    private fun gpodder(account: Account, secret: String?): ServerSource? {
        val base = account.address.toHttpUrlOrNull() ?: return null
        val auth = secret?.let {
            try {
                GpodderClient.json.decodeFromString(GpodderAuth.serializer(), it)
            } catch (e: Exception) {
                null
            }
        }
        val client = auth?.let { GpodderClient(http, base, account.user, it.password, it.device) }
        val caption = account.device.ifEmpty { auth?.device.orEmpty() }
        // While Nextcloud keeps the podcasts in step, this account is kept but asks nothing.
        return GpodderSource(account.id, client, feeds, caption, warn = { Log.w("GpodderSource", it) }, active = podcastsWith == null)
    }

    private fun immich(account: Account, secret: String?): ServerSource? {
        val base = account.address.toHttpUrlOrNull() ?: return null
        return ImmichSource(account.id, secret?.let { ImmichClient(http, base, it) })
    }

    // The device id episode actions sent to Nextcloud go under; its app keeps no devices, so only other apps reading the actions see it.
    private fun deviceName() = GpodderSignIn.deviceId(clientInfo.device)

    // The sources that are always there: the phone's own media and the feeds subscribed to on it.
    private fun phone() = listOf(LabelledSource(local, LOCAL_LABEL), LabelledSource(feeds, FeedSource.LABEL))

    private fun absAuth(secret: String?): AbsAuth? = secret?.let {
        try {
            AbsClient.json.decodeFromString(AbsAuth.serializer(), it)
        } catch (e: Exception) {
            null
        }
    }

    private fun jellyfinAuth(secret: String?): JellyfinAuth? = secret?.let {
        try {
            JellyfinClient.json.decodeFromString(JellyfinAuth.serializer(), it)
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        const val LOCAL_LABEL = "this phone"
        const val NEXTCLOUD_LABEL = "nextcloud"
        const val CANNOT_SAVE = "the sign-in worked, but this phone could not store it safely: try again"
        const val ONE_SYNC = "only one podcast sync account at a time: sign out of the one there first"
        const val ONE_IMMICH = "only one immich server at a time: sign out of the one there first"
        private const val IMMICH_LABEL = "immich"
        private const val TAG = "Sources"

        /** A new account's id, which is also its source name: no colons, unique enough for one phone. */
        fun newId(kind: String, random: SecureRandom = SecureRandom()): String =
            kind + "-" + SubsonicAuth.hex(ByteArray(4).also(random::nextBytes))

        /** A device id for a new sign-in: the server ties the token to it. */
        fun newDeviceId(random: SecureRandom = SecureRandom()): String = SubsonicAuth.hex(ByteArray(16).also(random::nextBytes))
    }
}
