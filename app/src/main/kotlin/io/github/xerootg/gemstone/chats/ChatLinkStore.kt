package io.github.xerootg.gemstone.chats

import io.github.xerootg.gemstone.automation.SealedList
import io.github.xerootg.gemstone.contacts.AppPresence
import io.github.xerootg.gemstone.data.Pin
import io.github.xerootg.gemstone.sources.KeyValues
import io.github.xerootg.gemstone.sources.SecretBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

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

/**
 * The owner's conversation links, in their order, kept sealed under [KEY] beside the sign-ins
 * (see [SealedList]); every change and the first read go off the main thread. [unpin] takes a
 * removed link's pin off home, on the main thread, and returns once it is gone.
 */
class ChatLinks(values: KeyValues, box: SecretBox, private val unpin: suspend (String) -> Unit) {
    val store = SealedList(values, box, KEY, ChatLink.serializer(), ChatLink::id, { it, id -> it.copy(id = id) })

    /** Reads the kept links if they are not read yet. */
    suspend fun load() = withContext(Dispatchers.IO) { store.load() }

    /**
     * Keeps [link], as a new one when [adding] (under a new id) or in place of the saved one with
     * its id; the link as kept, or null when it could not be sealed and nothing was kept.
     */
    suspend fun save(link: ChatLink, adding: Boolean): ChatLink? = withContext(Dispatchers.IO) {
        runCatching { if (adding) store.add(link) else link.also(store::edit) }.getOrNull()
    }

    /** Forgets the link [id] and takes its pin off home; false when the list could not be written. */
    suspend fun remove(id: String): Boolean {
        val removed = withContext(Dispatchers.IO) { runCatching { store.remove(id) }.isSuccess }
        if (removed) unpin(id)
        return removed
    }

    suspend fun move(id: String, by: Int) = withContext(Dispatchers.IO) { runCatching { store.move(id, by) } }

    suspend fun reload() = withContext(Dispatchers.IO) { store.reload() }

    suspend fun startOver() = withContext(Dispatchers.IO) { runCatching { store.startOver() } }

    /** The saved links of [app], in the owner's order; none while the list is not read or cannot be. */
    fun of(app: ChatApp): List<ChatLink> = if (store.unreadable.value) emptyList() else store.items.value.orEmpty().filter { it.app == app.id }

    companion object {
        const val KEY = "conversationLinks"

        /** The line for a kept list that cannot be read. */
        const val UNREADABLE = "the saved conversation links could not be read on this phone"
    }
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
