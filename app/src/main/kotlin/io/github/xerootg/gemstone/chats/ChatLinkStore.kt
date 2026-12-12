package io.github.xerootg.gemstone.chats

import io.github.xerootg.gemstone.automation.SealedList
import io.github.xerootg.gemstone.contacts.AppPresence
import io.github.xerootg.gemstone.data.Pin
import io.github.xerootg.gemstone.sources.KeyValues
import io.github.xerootg.gemstone.sources.SecretBox
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.util.concurrent.ConcurrentHashMap

/**
 * A conversation the owner pinned by its link: their [name] for it, the [app] (a [ChatApp] id)
 * and the link as it opens ([address], see [ChatTarget]). [pkg] is the installed package it was
 * added from, for an app installed as two (WhatsApp and WhatsApp Business), so its pin opens in
 * the same one as its row on that app's page; null when it was added from nowhere in particular.
 * A link names a person or a server, so it is only ever kept sealed and prints nothing of itself.
 */
@Serializable
data class ChatLink(val id: String, val name: String, val app: String, val address: String, val pkg: String? = null) {
    override fun toString() = "ChatLink($id)"

    /** What the link names, read again from it: null for one that is no longer a link this version takes. */
    val target: ChatTarget? get() = readChatLink(address).target?.takeIf { it.app.id == app }
}

/** How a save went. */
sealed interface ChatLinkSave {
    /** Kept, and pinned or its pin renamed: [link] as kept. */
    data class Kept(val link: ChatLink) : ChatLinkSave

    /** It could not be sealed, and nothing was kept. */
    data object NotSealed : ChatLinkSave

    /** The link being edited was removed meanwhile, and nothing was kept. */
    data object Gone : ChatLinkSave
}

/** Home's pins for conversation links, which the links' store keeps in step with the links. */
interface ChatPins {
    /** Puts [link] on home when [adding]; otherwise renames its pin, if it has one, to [link]'s name. */
    suspend fun pinned(link: ChatLink, adding: Boolean)

    /** Takes the pin of the link [id] off home, returning once it is gone. */
    suspend fun unpinned(id: String)
}

/**
 * The owner's conversation links, in their order, kept sealed under [KEY] beside the sign-ins
 * (see [SealedList]); every change and the first read go off the main thread ([io]). Saving and
 * removing each run whole in [scope], the application's, and cannot be cancelled: a link and its
 * home pin ([pins]) change together, whatever happens to the page that asked.
 */
class ChatLinks(
    values: KeyValues,
    box: SecretBox,
    private val scope: CoroutineScope,
    private val pins: ChatPins,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    val store = SealedList(values, box, KEY, ChatLink.serializer(), ChatLink::id, { it, id -> it.copy(id = id) })

    // One change at a time, so a save and a remove never interleave between a link and its pin.
    private val changes = Mutex()

    // Each form's draft, by its id: the id its link was kept under, and its latest save.
    private val kept = ConcurrentHashMap<String, String>()
    private val saves = ConcurrentHashMap<String, Deferred<ChatLinkSave>>()

    /** Reads the kept links if they are not read yet. */
    suspend fun load() = withContext(io) { store.load() }

    /**
     * Keeps [link] for the form whose draft is [draft], as a new one when [adding] (under a new id)
     * or in place of the saved one with its id, and puts a new one on home or renames an edited
     * one's pin. A draft saved before is changed in place, not added again. The result says how it
     * went (see [ChatLinkSave]); see [saving].
     */
    fun save(draft: String, link: ChatLink, adding: Boolean): Deferred<ChatLinkSave> =
        scope.async(start = CoroutineStart.LAZY) { withContext(NonCancellable) { changes.withLock { keep(draft, link, adding) } } }
            .also { saves[draft] = it; it.start() }

    /** The latest save of the form whose draft is [draft], running or done, or null when it has none. */
    fun saving(draft: String): Deferred<ChatLinkSave>? = saves[draft]

    private suspend fun keep(draft: String, link: ChatLink, adding: Boolean): ChatLinkSave {
        // The id to change: the one this draft was kept under, or the edited link's.
        val id = kept[draft] ?: link.id.takeUnless { adding }
        var added = false
        val saved = withContext(io) {
            runCatching {
                store.holding {
                    store.load()
                    val there = id != null && store.items.value.orEmpty().any { it.id == id }
                    // A new link saved again is changed in place; one removed since is kept anew.
                    added = adding && !there
                    when {
                        added -> store.add(link)
                        // An edited link removed meanwhile is not brought back, nor said to be kept.
                        !there -> null
                        else -> link.copy(id = id!!).also(store::edit)
                    }
                }
            }
        }
        val kept = saved.getOrElse { return ChatLinkSave.NotSealed } ?: return ChatLinkSave.Gone
        this.kept[draft] = kept.id
        pins.pinned(kept, adding = added)
        return ChatLinkSave.Kept(kept)
    }

    /** Forgets the link [id] and takes its pin off home, both or neither; false when the list could not be written. */
    fun remove(id: String): Deferred<Boolean> = scope.async {
        withContext(NonCancellable) {
            changes.withLock {
                val removed = withContext(io) { runCatching { store.remove(id) }.isSuccess }
                if (removed) pins.unpinned(id)
                removed
            }
        }
    }

    suspend fun move(id: String, by: Int) = withContext(io) { runCatching { store.move(id, by) } }

    suspend fun reload() = withContext(io) { store.reload() }

    suspend fun startOver() = withContext(io) { runCatching { store.startOver() } }

    /**
     * The saved links of [app] that show on its page for the package [pkg], in the owner's order;
     * none while the list is not read or cannot be. See [linksFor].
     */
    fun of(app: ChatApp, pkg: String, installed: (String) -> Boolean): List<ChatLink> =
        if (store.unreadable.value) emptyList() else linksFor(store.items.value.orEmpty(), app, pkg, installed)

    companion object {
        const val KEY = "conversationLinks"

        /** The line for a kept list that cannot be read. */
        const val UNREADABLE = "the saved conversation links could not be read on this phone"
    }
}

/**
 * The [links] of [app] that belong on the page of its package [pkg]: those added from that
 * package, and those kept with none of [app]'s packages (added from settings, or before links kept
 * one) on the page of the app's everyday package, or of its first [installed] one while that one
 * is not, so they show on one page only and open where they show.
 */
fun linksFor(links: List<ChatLink>, app: ChatApp, pkg: String, installed: (String) -> Boolean): List<ChatLink> {
    val home = app.packages.firstOrNull(installed) ?: app.packages.first()
    return links.filter { it.app == app.id && (it.pkg == pkg || it.pkg !in app.packages && pkg == home) }
}

/** The pin for [link]: its id, with its name and app kept to name the pin once the link cannot be read. */
fun chatPin(link: ChatLink) = Pin.ChatLink(link.id, link.name, link.app)

/** Where a conversation link pin stands. */
sealed interface ChatPinState {
    /** The kept links are not read yet. */
    data object Reading : ChatPinState

    data object Unreadable : ChatPinState
    data object Gone : ChatPinState
    data object AppGone : ChatPinState
    data object AppOff : ChatPinState

    /** It opens: [link] in the installed app [pkg]. */
    data class Ready(val link: ChatLink, val target: ChatTarget, val pkg: String) : ChatPinState
}

/**
 * Where [pin] stands among the saved [links] (null until read; [unreadable] when they cannot be),
 * with its app's packages as [presence] finds them. The list is asked before the app, as a link
 * that is gone needs no app. An app installed under any of its packages and on is the one opened,
 * the package the link was added from first; one only turned off is told apart from one that is
 * gone, as it opens once turned on again.
 */
fun chatPinState(pin: Pin.ChatLink, links: List<ChatLink>?, unreadable: Boolean, presence: (String) -> AppPresence): ChatPinState {
    if (unreadable) return ChatPinState.Unreadable
    links ?: return ChatPinState.Reading
    val link = links.firstOrNull { it.id == pin.id } ?: return ChatPinState.Gone
    val target = link.target ?: return ChatPinState.Gone
    val packages = (listOfNotNull(link.pkg).filter { it in target.app.packages } + target.app.packages).distinct()
    val found = packages.map { it to presence(it) }
    found.firstOrNull { it.second == AppPresence.Ready }?.let { return ChatPinState.Ready(link, target, it.first) }
    return if (found.any { it.second == AppPresence.Off }) ChatPinState.AppOff else ChatPinState.AppGone
}

/** The line under a pin that cannot be opened, saying why, or null when it can be (or is still being read). */
fun chatPinLine(state: ChatPinState, appName: String): String? = when (state) {
    ChatPinState.Reading, is ChatPinState.Ready -> null
    ChatPinState.Unreadable -> ChatLinks.UNREADABLE
    ChatPinState.Gone -> "hold to remove: this link is no longer saved"
    ChatPinState.AppGone -> "hold to remove: $appName is not installed"
    ChatPinState.AppOff -> "opens once $appName is turned on again"
}

/** A pin or row's title: the owner's name and the app ("ana · discord"). */
fun chatTitle(name: String, app: String) = "$name · $app"
