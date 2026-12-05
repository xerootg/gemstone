package io.github.xerootg.zunelauncher.data

// What one notification says about a conversation, free of Android types so the grouping
// built on it can be tested. Held in memory only: nothing here is ever written down or logged.

/** One message as a notification carries it. [sender] is null when the owner wrote it. */
data class Message(val sender: String?, val text: String, val time: Long)

/**
 * A notification that an app marked as a message, or gave a conversation's layout.
 * [owner] is the app and user (`package#userSerial`); [shortcut] is the conversation the app
 * filed it under, when it says. [canReply] and [canMarkRead] say whether the app put those
 * actions on it; the actions themselves stay with the notification service.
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
)
