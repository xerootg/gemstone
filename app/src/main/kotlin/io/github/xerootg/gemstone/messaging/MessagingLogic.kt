package io.github.xerootg.gemstone.messaging

import io.github.xerootg.gemstone.data.Message
import io.github.xerootg.gemstone.data.MessageNote

// The decisions behind the messaging pages, kept free of Android so they can be tested.

/**
 * What is new in one conversation: the messages its notifications carry, oldest first. [filed]
 * is whether the app filed it under a conversation of its own rather than a lone notification.
 * [openKey] is the newest notification, which tapping opens; [replyKey] and [markReadKey] are
 * the newest ones that offer those actions, or null when none does.
 */
class Conversation(
    val id: String,
    val owner: String,
    val title: String,
    val group: Boolean,
    val filed: Boolean,
    val messages: List<Message>,
    val time: Long,
    val openKey: String,
    val replyKey: String?,
    val markReadKey: String?,
)

/**
 * Which conversation a notification belongs to: the app and user, and the conversation the app
 * filed it under. Without one, the notification stands alone; names are never matched, so two
 * people who share a name are never merged.
 */
fun conversationId(note: MessageNote): String = note.owner + "|" + (note.shortcut ?: "note:" + note.key)

/**
 * The conversations among [notes] from the [chosen] apps, the newest first. Ordinary
 * notifications count only from the apps in [ordinaryFrom]: the ones the owner chose, not the
 * ones merely suggested before any choice.
 */
fun conversationsOf(
    notes: List<MessageNote>,
    chosen: Set<String>,
    ordinaryFrom: Set<String> = chosen,
): List<Conversation> =
    notes.filter { it.owner in chosen && (!it.ordinary || it.owner in ordinaryFrom) }
        .groupBy(::conversationId)
        .map { (id, group) ->
            val newest = group.sortedWith(compareByDescending<MessageNote> { it.time }.thenBy { it.key })
            val head = newest.first()
            // Apps repeat recent messages on each update; the same message is shown once.
            val messages = newest.asReversed().flatMap { it.messages }.distinct().sortedBy { it.time }
            Conversation(
                id = id,
                owner = head.owner,
                title = head.title,
                group = group.any { it.group },
                filed = head.shortcut != null,
                messages = messages,
                time = maxOf(head.time, messages.lastOrNull()?.time ?: 0L),
                openKey = head.key,
                replyKey = newest.firstOrNull { it.canReply }?.key,
                markReadKey = newest.firstOrNull { it.canMarkRead }?.key,
            )
        }
        .sortedWith(compareByDescending<Conversation> { it.time }.thenBy { it.id })

/**
 * [live] if it is still the conversation a page was opened for with [title], else null. One the
 * app filed keeps who it is with when it is renamed. A lone notification is known only by its
 * key, and some apps reuse one notification for whoever wrote last; there a different name means
 * a different person, so the page must not carry on as if it were the same conversation.
 */
fun stillOpenFor(live: Conversation?, title: String): Conversation? = live?.takeIf { samePerson(it.filed, it.title, title) }

/**
 * Whether [note] is still part of the conversation [id] that a page was opened for with [title],
 * by the same rule as [stillOpenFor]. The notification service asks this of the notification as
 * it is at the moment of a reply or mark-as-read, so the action cannot reach someone else.
 */
fun noteIsFor(note: MessageNote, id: String, title: String): Boolean =
    conversationId(note) == id && samePerson(note.shortcut != null, note.title, title)

private fun samePerson(filed: Boolean, liveTitle: String, title: String): Boolean = filed || liveTitle == title

/**
 * One key per message that stays with it as new messages arrive and old ones drop off, so a
 * list moves its rows instead of rebuilding them. A repeat of the same key gets a count.
 */
fun messageKeys(messages: List<Message>): List<String> {
    val seen = HashMap<String, Int>()
    return messages.map { message ->
        val key = "m${message.time}|${message.sender}|${message.text.hashCode()}"
        val count = seen.merge(key, 1, Int::plus)!!
        if (count == 1) key else "$key#$count"
    }
}

/** Who wrote [message], as shown over it: the owner is "you", others by name in a group. */
fun senderLabel(message: Message, group: Boolean): String? = when {
    message.sender == null -> "you"
    group -> message.sender
    else -> null
}

/** The newest message in one line, its writer in front where that is needed to read it. */
fun latestLine(conversation: Conversation): String {
    val last = conversation.messages.lastOrNull() ?: return ""
    val who = senderLabel(last, conversation.group)
    return if (who.isNullOrEmpty()) last.text else "$who: ${last.text}"
}

/** The package of an owner key (`package#userSerial`). */
fun packageOf(owner: String): String = owner.substringBefore('#')

/**
 * The apps to suggest before the owner has chosen: the phone's default text-message app, which
 * the system names for the owner's own profile only ([smsOwner], its owner key there), and any
 * app seen posting a message. A work profile's copy of the text app is not suggested unless it
 * posts. Only installed apps are suggested.
 */
fun suggestedApps(installed: Collection<String>, smsOwner: String?, posters: Set<String>): Set<String> =
    installed.filterTo(LinkedHashSet()) { it == smsOwner || it in posters }

/**
 * The chosen apps after the owner turns [owner] on or off. Before any choice was [saved], the
 * suggestions are what the owner sees switched on, so the first change starts from them.
 */
fun toggledApps(saved: Set<String>?, suggested: Set<String>, owner: String, on: Boolean): Set<String> {
    val base = saved ?: suggested
    return if (on) base + owner else base - owner
}

private val Words = listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve")

/** A count in words up to twelve, then in figures. */
fun countWord(count: Int): String = Words.getOrNull(count - 1) ?: count.toString()

/** Home's small line under "messaging": how many conversations are new, or nothing when none are. */
fun newConversationsLine(count: Int): String? = when {
    count <= 0 -> null
    count == 1 -> "one new conversation"
    else -> "${countWord(count)} new conversations"
}

/** The line under "choose apps": what is chosen, or what is suggested until the owner chooses. */
fun chooserLine(saved: Boolean, chosen: List<String>): String = when {
    saved && chosen.isEmpty() -> "none chosen; tap to choose"
    saved -> "${countWord(chosen.size)} chosen: ${chosen.joinToString(", ")}"
    chosen.isEmpty() -> "tap to choose the apps you message with"
    else -> "suggested: ${chosen.joinToString(", ")}; tap to choose"
}

/** Whether a conversation's "open in" button can be used, and if not, the line saying why. */
class OpenButton(val enabled: Boolean, val why: String?)

/**
 * While the notification is [live] the button opens through the notification itself, which needs
 * no launcher entry; after that only through the app, when it is [installed]. Until the apps list
 * is [appsKnown] no reason is given, as an app not found yet is not an app gone.
 */
fun openButton(live: Boolean, installed: Boolean, appsKnown: Boolean): OpenButton {
    val enabled = live || installed
    return OpenButton(enabled, if (!enabled && appsKnown) "the app is no longer installed" else null)
}
