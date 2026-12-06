package io.github.xerootg.zunelauncher.automation.commands

import io.github.xerootg.zunelauncher.automation.ActionProvider
import io.github.xerootg.zunelauncher.automation.ActionSource
import io.github.xerootg.zunelauncher.automation.AutomationAction
import io.github.xerootg.zunelauncher.automation.FireRequest
import io.github.xerootg.zunelauncher.automation.Fired
import io.github.xerootg.zunelauncher.automation.Listing
import io.github.xerootg.zunelauncher.automation.Pinned
import io.github.xerootg.zunelauncher.automation.Risk
import io.github.xerootg.zunelauncher.automation.SealedList
import io.github.xerootg.zunelauncher.automation.Section
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine

/**
 * Why commands cannot be started right now, as last looked: [all] for the whole kind (Tasker not
 * installed, say), or [each] by command id (a shortcut its app no longer offers).
 */
data class Look(val all: String? = null, val each: Map<String, String> = emptyMap()) {
    fun of(id: String): String? = all ?: each[id]
}

/** What starts one kind of command on this phone. Both ask the system, so both run off the main thread. */
interface Opener<T : Command> {
    /** Why any of [commands] cannot be started now. */
    fun look(commands: List<T>): Look

    /** Starts [command] once, and never again whatever happens; the failure is in the result, never thrown. */
    fun open(command: T): Fired
}

/**
 * One kind of command as actions, kept in [store] in the owner's order: every one the owner set
 * up is shown, so its section is there while there is one to use. [kind] is the word under a
 * row, [title] its section's name, [verb] what a tap does, and [line] what a row says about one.
 *
 * Whether each can be started is looked at again when the page or settings asks ([refresh]) and
 * after each firing; until the first look a command is taken as usable. Firing looks once more
 * before starting it, and one that cannot be started is not, so a pin tapped after its app went
 * away says why rather than doing nothing. Nothing is ever started twice for one firing.
 */
class CommandActions<T : Command>(
    override val id: String,
    val kind: String,
    val title: String,
    private val verb: String,
    val store: SealedList<T>,
    private val opener: Opener<T>,
    val line: (T) -> String,
) : ActionProvider, ActionSource {
    private val _look = MutableStateFlow<Look?>(null)

    /** The latest look, null before the first. */
    val look: StateFlow<Look?> = _look

    override val provider: ActionProvider get() = this

    /** The line for a kept list that cannot be read. */
    val unreadableLine = "the saved $title could not be read on this phone"

    /**
     * [command] as an action, greyed by [look]; a screen passes the look it follows as state, so
     * its rows change when the look does.
     */
    fun action(command: T, look: Look? = _look.value) = AutomationAction(
        "$id:${command.id}",
        command.name,
        kind,
        if (command.guarded) Risk.Guarded else Risk.Plain,
        verb,
        blocked = look?.of(command.id),
    )

    override fun sections(visiting: String?): List<Section> {
        val items = store.items.value
        return if (!items.isNullOrEmpty() && !store.unreadable.value) listOf(Section(id, title)) else emptyList()
    }

    override fun pinned(key: String, name: String): Pinned {
        val items = store.items.value ?: return Pinned.Opens(name, kind)
        // Pins stay while the list cannot be read, so they are there again once it can.
        if (store.unreadable.value) return Pinned.Unavailable(name, unreadableLine)
        return items.firstOrNull { it.id == key }?.let { Pinned.Known(action(it)) } ?: Pinned.Gone
    }

    override val updates: Flow<Any?> = combine(store.items, store.unreadable, _look) { items, unreadable, look -> Triple(items, unreadable, look) }

    /**
     * Opens the list if need be and looks again at what can be started; off the main thread.
     * With none saved there is nothing to grey, so the phone is asked nothing (looking can wake
     * another app) unless [always], for settings, which says what to set up before adding one.
     */
    fun refresh(always: Boolean = false) {
        store.load()
        val items = store.items.value.orEmpty()
        _look.value = if (items.isEmpty() && !always) Look() else opener.look(items)
    }

    override suspend fun actions(): Listing {
        refresh()
        return Listing.Listed(store.items.value.orEmpty().map(::action))
    }

    override suspend fun fire(request: FireRequest): Fired {
        store.load()
        val command = store.items.value?.firstOrNull { it.id == request.action.key } ?: return Fired.Failed(GONE)
        // Made guarded since the tap was decided (a pin on home, say): only a confirmation starts it now.
        if (command.guarded && request.action.risk != Risk.Guarded) return Fired.Failed(NOW_GUARDED)
        opener.look(listOf(command)).of(command.id)?.let { return Fired.Failed("not started: $it") }
        // Started only as it was looked at, with no edit in between: one made guarded while the
        // phone was asked is not started from a plain tap.
        return store.holding {
            if (store.items.value?.firstOrNull { it.id == command.id } != command) Fired.Failed(CHANGED) else opener.open(command)
        }
    }

    override suspend fun afterFire(request: FireRequest, result: Fired) = refresh()

    companion object {
        const val GONE = "it is no longer saved"
        const val NOW_GUARDED = "not started: it is guarded now; open it on the automation page"
        const val CHANGED = "not started: it was changed just now; try again"
    }
}
