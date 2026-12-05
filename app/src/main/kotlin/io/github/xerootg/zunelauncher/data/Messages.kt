package io.github.xerootg.zunelauncher.data

// What one notification says about a conversation, free of Android types so the grouping
// built on it can be tested. Held in memory only: nothing here is ever written down or logged.

/** One message as a notification carries it. [sender] is null when the owner wrote it. */
data class Message(val sender: String?, val text: String, val time: Long)

/**
 * A notification on the messaging page: one an app marked as a message or gave a conversation's
 * layout, or an ordinary one that stands alone (see [ordinaryNote]).
 * [owner] is the app and user (`package#userSerial`); [shortcut] is the conversation the app
 * filed it under, when it says. [canReply] and [canMarkRead] say whether the app put those
 * actions on it; the actions themselves stay with the notification service. [ordinary] marks
 * one that is neither a message nor laid out as a conversation.
 */
data class MessageNote(
    val key: String,
    val owner: String,
    val shortcut: String?,
    val title: String,
    val group: Boolean,
    val messages: List<Message>,
    val time: Long,
    val canReply: Boolean,
    val canMarkRead: Boolean,
    val ordinary: Boolean = false,
)

/** Who wrote a message when the notification names no one; never null, which means the owner. */
internal const val Someone = "someone"

/**
 * An ordinary notification, one with no conversation layout and not marked as a message, as an
 * entry of its own: [title] names it and [text], the expanded text where there is one, is its one
 * message. It never joins another, whatever the app files it under. Null when it is not news
 * (ongoing, a group's summary, media [playback]) or carries neither a title nor text. Whether its
 * app is one the owner chose is decided where the entries are listed.
 */
fun ordinaryNote(
    key: String,
    owner: String,
    title: String,
    text: String,
    time: Long,
    ongoing: Boolean,
    summary: Boolean,
    playback: Boolean,
    canReply: Boolean,
    canMarkRead: Boolean,
): MessageNote? {
    if (ongoing || summary || playback) return null
    val name = title.trim()
    val body = text.trim()
    if (name.isEmpty() && body.isEmpty()) return null
    return MessageNote(
        key = key,
        owner = owner,
        shortcut = null,
        title = name,
        group = false,
        messages = listOf(Message(name.ifEmpty { Someone }, body, time)),
        time = time,
        canReply = canReply,
        canMarkRead = canMarkRead,
        ordinary = true,
    )
}
