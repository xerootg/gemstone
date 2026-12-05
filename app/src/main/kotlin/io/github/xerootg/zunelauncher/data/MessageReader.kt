package io.github.xerootg.zunelauncher.data

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.os.Build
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

/**
 * Reads a notification as a message, or returns null when the app did not mark it as one and
 * did not give it a conversation's layout. Only what the notification itself carries is read.
 */
internal fun readMessage(sbn: StatusBarNotification, owner: String): Pair<MessageNote, NoteHandles>? {
    val notification = sbn.notification
    val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
    if (style == null && notification.category != Notification.CATEGORY_MESSAGE) return null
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

    // Actions the system itself suggests are not the app's; only the app's own may be used.
    val actions = notification.actions.orEmpty().filterNot { Build.VERSION.SDK_INT >= 29 && it.isContextual }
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

/** A message with no person was written by the owner; so was one whose person is the style's own user. */
private fun isOwner(person: Person?, user: Person?): Boolean {
    if (person == null) return true
    if (user == null) return false
    val key = person.key
    if (key != null && user.key != null) return key == user.key
    return !user.name.isNullOrBlank() && person.name?.toString() == user.name?.toString()
}
