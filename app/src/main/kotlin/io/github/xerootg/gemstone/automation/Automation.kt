package io.github.xerootg.gemstone.automation

import android.util.Log
import io.github.xerootg.gemstone.automation.commands.CommandActions
import io.github.xerootg.gemstone.automation.commands.Command
import io.github.xerootg.gemstone.automation.commands.LINK_PROVIDER
import io.github.xerootg.gemstone.automation.commands.LinkCommand
import io.github.xerootg.gemstone.automation.commands.Openers
import io.github.xerootg.gemstone.automation.commands.SHORTCUT_PROVIDER
import io.github.xerootg.gemstone.automation.commands.ShortcutCommand
import io.github.xerootg.gemstone.automation.commands.TASKER_PROVIDER
import io.github.xerootg.gemstone.automation.commands.TaskerTask
import io.github.xerootg.gemstone.automation.commands.shownLink
import io.github.xerootg.gemstone.automation.homeassistant.HA_PROVIDER
import io.github.xerootg.gemstone.automation.homeassistant.HaAddresses
import io.github.xerootg.gemstone.automation.homeassistant.HaApp
import io.github.xerootg.gemstone.automation.homeassistant.HaCache
import io.github.xerootg.gemstone.automation.homeassistant.HaClient
import io.github.xerootg.gemstone.automation.homeassistant.HaDomain
import io.github.xerootg.gemstone.automation.homeassistant.HaRouter
import io.github.xerootg.gemstone.automation.homeassistant.HaSignIn
import io.github.xerootg.gemstone.automation.homeassistant.HaSignInResult
import io.github.xerootg.gemstone.automation.homeassistant.HaSource
import io.github.xerootg.gemstone.automation.homeassistant.HomeAssistantActions
import io.github.xerootg.gemstone.automation.webhooks.WebHook
import io.github.xerootg.gemstone.automation.webhooks.WebHookActions
import io.github.xerootg.gemstone.automation.webhooks.WebHookStore
import io.github.xerootg.gemstone.automation.webhooks.webHookActionId
import io.github.xerootg.gemstone.data.Pin
import io.github.xerootg.gemstone.sources.Account
import io.github.xerootg.gemstone.sources.AccountStore
import io.github.xerootg.gemstone.sources.KeyValues
import io.github.xerootg.gemstone.sources.SecretBox
import io.github.xerootg.gemstone.sources.feeds.Blobs
import io.github.xerootg.gemstone.sources.Sources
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
 * beside it; one at a time. Web hooks, Tasker tasks, app shortcuts and links are kept sealed in
 * [values], each kind started on the phone by its part of [openers]. Opening a seal reads the
 * key store, so every one is opened off the main thread. [dropPins] takes the home pins whose
 * action id matches off home (the app does it on the main thread) and returns once they are
 * gone: pins of a removed web hook or command, and every Home Assistant pin once a different
 * server, or a server with none on record before it, is signed in, whose entities only share
 * their ids by chance.
 *
 * The owner's chosen scenes and locks are kept by the server's address, so signing out and back
 * in to the same server finds them again; they are forgotten once a different server signs in.
 *
 * [networks] says what the phone is connected to, so a call is not tried with no network at all
 * and a home network address is reached through Wi-Fi without internet; [kept] holds the server's
 * last scenes and locks outside backups, so the page shows them before any network answers; and
 * [haApp] is Home Assistant's own app, offered as the way round when the server cannot be reached.
 */
class Automation(
    private val accounts: AccountStore,
    private val values: KeyValues,
    box: SecretBox,
    private val http: ActionHttp,
    openers: Openers,
    val networks: Networks = Networks.Unknown,
    private val kept: Blobs? = null,
    val haApp: HaApp = HaApp.None,
    private val dropPins: suspend ((String) -> Boolean) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val hooks = WebHookStore(values, box)
    private val hookActions = WebHookActions(hooks, http.send, networks, time = http.time)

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

    /** The Tasker tasks the owner added by name. */
    val tasker = CommandActions(
        TASKER_PROVIDER, "tasker task", "tasker", "run",
        SealedList(values, box, "${COMMANDS}tasker", TaskerTask.serializer(), TaskerTask::id, { it, id -> it.copy(id = id) }),
        openers.tasker,
    ) { "tasker task" }

    /** Apps' shortcuts the owner chose, each named by them. */
    val appShortcuts = CommandActions(
        SHORTCUT_PROVIDER, "app shortcut", "app shortcuts", "open",
        SealedList(values, box, "${COMMANDS}shortcuts", ShortcutCommand.serializer(), ShortcutCommand::id, { it, id -> it.copy(id = id) }),
        openers.shortcuts,
    ) { it.appName }

    /** Addresses opened with the app that handles them; shown with everything after the host hidden. */
    val links = CommandActions(
        LINK_PROVIDER, "link", "links", "open",
        SealedList(values, box, "${COMMANDS}links", LinkCommand.serializer(), LinkCommand::id, { it, id -> it.copy(id = id) }),
        openers.links,
    ) { shownLink(it.address) }

    /** The kinds of command, in the order the page and settings show them. */
    val commands: List<CommandActions<*>> = listOf(tasker, appShortcuts, links)

    /** Every kind of action, in the order the page and settings show them. A further kind is added here. */
    val sources: List<ActionSource> = listOf(HaSource(_homeAssistant, choices), hookActions) + commands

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

    /**
     * [action] as it stands now, for trying it again after a failure: a Home Assistant lock by
     * the state last read, which may have changed since, and anything else as it was fired.
     */
    fun current(action: AutomationAction): AutomationAction {
        if (action.provider != HA_PROVIDER) return action
        val ha = _homeAssistant.value ?: return action
        return ha.entity(action.key)?.let(ha::actionOf) ?: action
    }

    /** What [pin] stands for now, without asking any server. */
    fun pinned(pin: Pin.Action): Pinned = pinned(pin, sources)

    /** Where the page opens for the action with id [focus]. */
    fun sectionIndex(focus: String?, sections: List<Section>): Int = sectionIndex(focus, sections, sources)

    // One build at a time, since one may wait for the pins to go.
    private val building = Mutex()

    /** Whether a kept list is still being opened, so the page waits rather than starting without it. */
    fun listsLoading(): Boolean = hooks.hooks.value == null || commands.any { it.store.items.value == null }

    /** The name of the first kept list that cannot be read, or null when all can. */
    fun unreadableList(): String? = when {
        hooks.unreadable.value -> "web hooks"
        else -> commands.firstOrNull { it.store.unreadable.value }?.title
    }

    init {
        scope.launch { hooks.load() }
        commands.forEach { kind -> scope.launch { refresh(kind) } }
        // A sign-out anywhere (the accounts page included) shows here as the account going.
        scope.launch { accounts.accounts.collect { build() } }
    }

    /**
     * Signs in to a Home Assistant server with a long-lived access token and, when the server
     * takes it, saves the account (replacing [id], or adding one) with the token sealed. [home]
     * is its optional address on the home network, tried along with [address], on the [homeWifi] networks when
     * any are named. [typed] is the token as typed; empty, for a saved server, it keeps the
     * one already sealed. Null when it worked, otherwise the one line that says why not.
     */
    suspend fun signIn(id: String?, address: String, typed: String, home: String = "", homeWifi: List<String> = emptyList()): String? {
        if (id == null && accounts.accounts.value.any { it.kind == Account.HOME_ASSISTANT }) return ONE_SERVER
        // Left empty for a saved server, the token it has keeps on: Home Assistant shows a token
        // only once, so changing the addresses must not mean making a new one.
        val token = if (id != null && typed.isEmpty()) withContext(Dispatchers.IO) { accounts.secret(id) } ?: return KEPT_TOKEN_GONE else typed
        return when (val result = HaSignIn.signIn(http.read, http.send, address, token, home, homeWifi, networks, http.time)) {
            is HaSignInResult.Refused -> result.line
            is HaSignInResult.Done -> withContext(Dispatchers.IO) {
                val addresses = result.addresses
                val account = Account(
                    id ?: Sources.newId(Account.HOME_ASSISTANT),
                    Account.HOME_ASSISTANT,
                    addresses.outside.toString(),
                    "",
                    result.label,
                    homeAddress = addresses.home?.toString().orEmpty(),
                    homeWifi = addresses.homeWifi,
                )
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

    /**
     * Opens [kind]'s list if need be and looks again at what can be started, in the background;
     * [always] looks even with none saved (see [CommandActions.refresh]).
     */
    fun refreshLater(kind: CommandActions<*>, always: Boolean = false) {
        scope.launch { refresh(kind, always) }
    }

    private fun refresh(kind: CommandActions<*>, always: Boolean = false) {
        try {
            kind.refresh(always)
        } catch (e: Exception) {
            Log.w(TAG, "cannot look at the ${kind.title}: ${e.javaClass.simpleName}")
        }
    }

    /** Saves a new command of [kind], or the edited one, sealing it off the main thread; false when the phone could not. */
    suspend fun <T : Command> save(kind: CommandActions<T>, command: T, adding: Boolean): Boolean = withContext(Dispatchers.IO) {
        try {
            if (adding) kind.store.add(command) else kind.store.edit(command)
        } catch (e: Exception) {
            Log.w(TAG, "cannot seal the ${kind.title}: ${e.javaClass.simpleName}")
            return@withContext false
        }
        // Kept by now whatever the look finds: a look that fails is not a failed save.
        refresh(kind, always = true)
        true
    }

    /** Removes the command [id] of [kind], and its pin once it is gone; one that cannot be sealed stays, pin and all. */
    fun remove(kind: CommandActions<*>, id: String) = change(kind.store) {
        remove(id)
        dropPins { it == "${kind.id}:$id" }
    }

    /** Moves, removes, reloads or starts over one of the kept lists, in the background; a change that cannot be sealed leaves it as it was. */
    fun <S : SealedList<*>> change(list: S, block: suspend S.() -> Unit) {
        scope.launch {
            try {
                list.block()
            } catch (e: Exception) {
                Log.w(TAG, "cannot change a kept list: ${e.javaClass.simpleName}")
            }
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
    fun change(block: suspend WebHookStore.() -> Unit) = change(hooks, block)

    // Makes the provider for the Home Assistant account, if there is one, when it changed.
    private suspend fun build(force: Boolean = false) = building.withLock {
        val account = accounts.accounts.value.firstOrNull { it.kind == Account.HOME_ASSISTANT }
        val current = _homeAssistant.value
        if (!force && current?.accountId == account?.id) return@withLock
        // Replaced from here on, whatever comes next: a read of it still under way keeps no copy.
        current?.retire()
        failedFor.value = null
        val base = account?.address?.toHttpUrlOrNull()
        // What was kept of a server signed out of is no longer shown anywhere.
        if (account == null) kept?.let(HaCache::forget)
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
        val made = if (account == null || base == null || token == null) {
            null
        } else {
            val addresses = HaAddresses(base, account.homeAddress.toHttpUrlOrNull(), account.homeWifi)
            HomeAssistantActions(
                account.id,
                account.address,
                HaClient(http.read, http.send, HaRouter(addresses, networks, http.time), token),
                cache = kept?.let { HaCache(it, account.address) },
            )
        }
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
        const val KEPT_TOKEN_GONE = "the saved token can no longer be opened on this phone: paste it, or a new one"
        private const val TAG = "Automation"

        /** Each kind of command's sealed list is kept under this and the kind's name. */
        internal const val COMMANDS = "commands:"

        // The address of the server Home Assistant pins were made on; an address is no secret.
        private const val LAST_SERVER = "ha:server"
    }
}
