package io.github.xerootg.zunelauncher.automation

import android.util.Log
import io.github.xerootg.zunelauncher.automation.homeassistant.HA_PROVIDER
import io.github.xerootg.zunelauncher.automation.homeassistant.HaClient
import io.github.xerootg.zunelauncher.automation.homeassistant.HaDomain
import io.github.xerootg.zunelauncher.automation.homeassistant.HaSignIn
import io.github.xerootg.zunelauncher.automation.homeassistant.HaSignInResult
import io.github.xerootg.zunelauncher.automation.homeassistant.HaSource
import io.github.xerootg.zunelauncher.automation.homeassistant.HomeAssistantActions
import io.github.xerootg.zunelauncher.automation.webhooks.WebHook
import io.github.xerootg.zunelauncher.automation.webhooks.WebHookActions
import io.github.xerootg.zunelauncher.automation.webhooks.WebHookStore
import io.github.xerootg.zunelauncher.automation.webhooks.webHookActionId
import io.github.xerootg.zunelauncher.data.Pin
import io.github.xerootg.zunelauncher.sources.Account
import io.github.xerootg.zunelauncher.sources.AccountStore
import io.github.xerootg.zunelauncher.sources.KeyValues
import io.github.xerootg.zunelauncher.sources.SecretBox
import io.github.xerootg.zunelauncher.sources.Sources
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The automation page's providers and where their actions are fired. A Home Assistant server
 * is an account like the media servers, kept in the same [accounts] store with its token sealed
 * beside it; one at a time. Web hooks are kept sealed in [values]. Opening either seal reads
 * the key store, so both are opened off the main thread. [dropPins] takes the home pins whose
 * action id matches off home (the app does it on the main thread) and returns once they are
 * gone: pins of a removed web hook, and every Home Assistant pin once a different server, or a
 * server with none on record before it, is signed in, whose entities only share their ids by
 * chance.
 *
 * The owner's chosen scenes and locks are kept by the server's address, so signing out and back
 * in to the same server finds them again; they are forgotten once a different server signs in.
 */
class Automation(
    private val accounts: AccountStore,
    private val values: KeyValues,
    box: SecretBox,
    private val http: ActionHttp,
    private val dropPins: suspend ((String) -> Boolean) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val hooks = WebHookStore(values, box)
    private val hookActions = WebHookActions(hooks, http.send)

    /** The owner's chosen scenes and locks, and their order. */
    val choices = ChoiceStore(values)

    private val _homeAssistant = MutableStateFlow<HomeAssistantActions?>(null)

    /** The signed-in Home Assistant server's actions, or null when none is signed in. */
    val homeAssistant: StateFlow<HomeAssistantActions?> = _homeAssistant

    // The id of the saved server a build could not make actions for, and why, cleared when the
    // next build starts, so a server still being made is not mistaken for one that failed.
    private val failedFor = MutableStateFlow<Pair<String, HaStatus>?>(null)

    /**
     * How the saved Home Assistant server stands, so settings and the page can say why its
     * actions are missing: a server just signed in, or the launcher just started, is still being
     * made, which is not the same as a token that cannot be opened.
     */
    val homeAssistantStatus: StateFlow<HaStatus> = combine(accounts.accounts, _homeAssistant, failedFor) { list, ha, failed ->
        val saved = list.firstOrNull { it.kind == Account.HOME_ASSISTANT }
        when {
            saved == null -> HaStatus.NONE
            ha?.accountId == saved.id -> HaStatus.READY
            failed?.first == saved.id -> failed.second
            else -> HaStatus.BUILDING
        }
    }.stateIn(scope, SharingStarted.Eagerly, HaStatus.BUILDING)

    /** Every kind of action, in the order the page and settings show them. A further kind is added here. */
    val sources: List<ActionSource> = listOf(HaSource(_homeAssistant, choices), hookActions)

    /** Every firing goes through here, which holds the exactly-once rule. */
    val firer = ActionFirer(scope) { sources.mapNotNull { it.provider } }

    /** A new value whenever anything a source says may have changed, for home and the page to follow. */
    val updates: StateFlow<List<Any?>> = combine(sources.map { it.updates }) { it.toList() }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** The automation page's sections as they stand, opened at the action with id [focus]; read again on each [updates]. */
    fun sections(focus: String?): List<Section> = pageSections(sources, focus)

    /**
     * Whether no server is signed in but the scenes or locks chosen on the last one are kept,
     * for when signing in to it again: the page then says it is signed out rather than that
     * nothing was ever chosen.
     */
    fun signedOutWithChoices(): Boolean {
        if (accounts.accounts.value.any { it.kind == Account.HOME_ASSISTANT }) return false
        val last = values.get(LAST_SERVER) ?: return false
        return listOf(HaDomain.SCENE, HaDomain.LOCK).any { !choices.chosen(last, it).isNullOrEmpty() }
    }

    /** What [pin] stands for now, without asking any server. */
    fun pinned(pin: Pin.Action): Pinned = pinned(pin, sources)

    /** Where the page opens for the action with id [focus]. */
    fun sectionIndex(focus: String?, sections: List<Section>): Int = sectionIndex(focus, sections, sources)

    // One build at a time, since one may wait for the pins to go.
    private val building = Mutex()

    init {
        scope.launch { hooks.load() }
        // A sign-out anywhere (the accounts page included) shows here as the account going.
        scope.launch { accounts.accounts.collect { build() } }
    }

    /**
     * Signs in to a Home Assistant server with a long-lived access token and, when the server
     * takes it, saves the account (replacing [id], or adding one) with the token sealed. Null
     * when it worked, otherwise the one line that says why not.
     */
    suspend fun signIn(id: String?, address: String, token: String): String? {
        if (id == null && accounts.accounts.value.any { it.kind == Account.HOME_ASSISTANT }) return ONE_SERVER
        return when (val result = HaSignIn.signIn(http.read, http.send, address, token)) {
            is HaSignInResult.Refused -> result.line
            is HaSignInResult.Done -> withContext(Dispatchers.IO) {
                val account = Account(id ?: Sources.newId(Account.HOME_ASSISTANT), Account.HOME_ASSISTANT, result.address.toString(), "", result.label)
                try {
                    accounts.save(account, token.trim())
                } catch (e: Exception) {
                    Log.w(TAG, "cannot seal the token: ${e.javaClass.simpleName}")
                    return@withContext Sources.CANNOT_SAVE
                }
                // Saved again with the same details, the account list may not change, but the token has.
                build(force = true)
                null
            }
        }
    }

    /** Runs [block] in the background, outliving the screen that asked; for reads only. */
    fun launch(block: suspend () -> Unit) {
        scope.launch { block() }
    }

    /** Saves a new web hook, or the edited one, sealing it off the main thread; false when the phone could not. */
    suspend fun save(hook: WebHook, adding: Boolean): Boolean = withContext(Dispatchers.IO) {
        try {
            if (adding) hooks.add(hook) else hooks.edit(hook)
            true
        } catch (e: Exception) {
            Log.w(TAG, "cannot seal the web hook: ${e.javaClass.simpleName}")
            false
        }
    }

    /** Removes a web hook, and its pin once it is gone; one that cannot be sealed stays, pin and all. */
    fun remove(id: String) = change {
        remove(id)
        dropPins { it == webHookActionId(id) }
    }

    /**
     * Moves, removes, reloads or starts the web hooks over, in the background since each seals
     * or opens the list; a change that cannot be sealed leaves the list as it was.
     */
    fun change(block: suspend WebHookStore.() -> Unit) {
        scope.launch {
            try {
                hooks.block()
            } catch (e: Exception) {
                Log.w(TAG, "cannot change the web hooks: ${e.javaClass.simpleName}")
            }
        }
    }

    // Makes the provider for the Home Assistant account, if there is one, when it changed.
    private suspend fun build(force: Boolean = false) = building.withLock {
        val account = accounts.accounts.value.firstOrNull { it.kind == Account.HOME_ASSISTANT }
        val current = _homeAssistant.value
        if (!force && current?.accountId == account?.id) return@withLock
        failedFor.value = null
        val base = account?.address?.toHttpUrlOrNull()
        if (account != null) {
            // Pins name entities by id alone, so another server's same-named scene must not take
            // them over: they are gone before the new server is published, and so is the choice.
            // With no server on record (a first sign-in, or pins restored from a backup that
            // leaves the sign-ins out) any Home Assistant pin is of unknown origin and goes too.
            val last = values.get(LAST_SERVER)
            if (last != account.address) {
                _homeAssistant.value = null
                dropPins { it.startsWith("$HA_PROVIDER:") }
                if (last != null) choices.forget(last, listOf(HaDomain.SCENE, HaDomain.LOCK))
                values.put(LAST_SERVER, account.address)
            }
        }
        val token = account?.let { accounts.secret(it.id) }
        val made = if (account == null || base == null || token == null) null else HomeAssistantActions(account.id, account.address, HaClient(http.read, http.send, base, token))
        failedFor.value = when {
            account == null || made != null -> null
            base == null -> account.id to HaStatus.BAD_ADDRESS
            else -> account.id to HaStatus.FAILED
        }
        _homeAssistant.value = made
    }

    /**
     * Where the saved Home Assistant server stands; see [homeAssistantStatus]. [FAILED] is a
     * token that could not be opened, [BAD_ADDRESS] a saved address that no longer reads as one.
     */
    enum class HaStatus {
        NONE,
        BUILDING,
        READY,
        FAILED,
        BAD_ADDRESS,
        ;

        /** Saved, but its actions could not be made. */
        val cannotUse: Boolean get() = this == FAILED || this == BAD_ADDRESS
    }

    companion object {
        const val ONE_SERVER = "one home assistant server at a time: sign out of the one there first"
        private const val TAG = "Automation"

        // The address of the server Home Assistant pins were made on; an address is no secret.
        private const val LAST_SERVER = "ha:server"
    }
}
