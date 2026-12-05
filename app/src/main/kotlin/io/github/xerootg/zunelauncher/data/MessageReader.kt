package io.github.xerootg.zunelauncher.data

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.Person

/**
 * The parts of a message notification that act: where tapping it leads, the app's own reply
 * action with the input that takes free text, and its mark-as-read action. Any may be missing.
 */
internal class NoteHandles(
    val open: PendingIntent?,
    val reply: Notification.Action?,
    val replyInput: RemoteInput?,
    val markRead: Notification.Action?,
)

private const val Attachment = "(attachment)"
private const val Someone = "someone"

private fun Notification.Action.freeFormInput(): RemoteInput? = remoteInputs?.firstOrNull { it.allowFreeFormInput }

/** The conversation layout the app gave [notification], or null when it gave none. */
internal fun conversationLayout(notification: Notification): NotificationCompat.MessagingStyle? =
    NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)

/** Whether the app marked [notification] as a message or gave it a conversation's [style]. */
internal fun isMessage(notification: Notification, style: NotificationCompat.MessagingStyle?): Boolean =
    style != null || notification.category == Notification.CATEGORY_MESSAGE

/**
 * Reads a message notification, one that [isMessage] accepts, with its conversation [style]. It
 * returns null when there is no text to show. Only what the notification itself carries is read.
 */
internal fun readMessage(sbn: StatusBarNotification, owner: String, style: NotificationCompat.MessagingStyle?): Pair<MessageNote, NoteHandles>? {
    val notification = sbn.notification
    val extras = notification.extras
    val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()

    val messages = style?.messages.orEmpty().mapNotNull { message ->
        val text = message.text?.toString()?.trim().orEmpty().ifEmpty { if (message.dataMimeType != null) Attachment else "" }
        if (text.isEmpty()) return@mapNotNull null
        // Someone else with no name must not read as the owner, who is the only null sender.
        val sender = if (isOwner(message.person, style?.user)) null else message.person?.name?.toString()?.trim().orEmpty().ifEmpty { Someone }
        Message(sender, text, message.timestamp)
    }.ifEmpty {
        // No conversation layout: the notification's own title and text are the one message.
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return null
        listOf(Message(title.ifEmpty { Someone }, text, sbn.postTime))
    }

    val who = style?.conversationTitle?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        ?: messages.lastOrNull { it.sender != null && it.sender != Someone }?.sender
        ?: title

    // Only the app's own actions are here: what the system suggests arrives separately, with
    // the notification's ranking, and is never read.
    val actions = notification.actions.orEmpty()
    val reply = actions.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY && it.freeFormInput() != null }
        ?: actions.firstOrNull { it.freeFormInput() != null }
    val markRead = actions.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ }

    val note = MessageNote(
        key = sbn.key,
        owner = owner,
        shortcut = notification.shortcutId?.takeIf { it.isNotEmpty() },
        title = who,
        group = style?.isGroupConversation == true,
        messages = messages,
        time = maxOf(sbn.postTime, messages.maxOf { it.time }),
        canReply = reply != null,
        canMarkRead = markRead != null,
    )
    return note to NoteHandles(notification.contentIntent, reply, reply?.freeFormInput(), markRead)
}

/**
 * A message with no person was written by the owner; so was one whose person is the style's own
 * user. That is decided by key, else by address, and by name only when the app gave neither:
 * many apps hand back the owner's own unkeyed person on the replies they echo, and reading those
 * as someone else would rename a one-to-one conversation after the owner.
 */
private fun isOwner(person: Person?, user: Person?): Boolean {
    if (person == null) return true
    if (user == null) return false
    if (person.key != null && user.key != null) return person.key == user.key
    if (person.uri != null && user.uri != null) return person.uri == user.uri
    return !user.name.isNullOrBlank() && person.name?.toString() == user.name?.toString()
}
