package io.github.xerootg.zunelauncher.data

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.UserManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class Note(val key: String, val title: String, val text: String, val time: Long, val open: PendingIntent?)

/** How a reply went: handed to the app, impossible because its notification is gone, or refused. */
enum class ReplyResult { Sent, Gone, Failed }

/**
 * Keeps the current notifications grouped by app, so each app's row can carry its own, and
 * reads the ones apps mark as messages for the messaging page. Only runs once the user has
 * given the launcher notification access. Everything it reads stays in memory: message text
 * is never written to disk or to the log.
 */
class NotificationService : NotificationListenerService() {
    override fun onListenerConnected() {
        instance = this
        _connected.value = true
        publish()
    }

    override fun onListenerDisconnected() {
        instance = null
        _connected.value = false
        _notes.value = emptyMap()
        _messages.value = emptyList()
        handles = emptyMap()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = publish()

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = publish()

    private fun publish() {
        val users = getSystemService(UserManager::class.java)
        val grouped = HashMap<String, MutableList<Note>>()
        val messages = ArrayList<MessageNote>()
        val acting = HashMap<String, NoteHandles>()
        val posting = HashSet<String>()
        val active = try {
            activeNotifications
        } catch (e: Exception) {
            Log.w("NotificationService", "cannot read notifications", e)
            return
        }
        for (sbn in active) {
            // Another app's notification can fail to read, a bundle that will not unpack for one;
            // that one is skipped so it cannot take the launcher down, now or on every reconnect.
            // Only the kind of failure is logged, never what the notification says.
            try {
                read(sbn, users, grouped, messages, acting, posting)
            } catch (e: Exception) {
                Log.w(Tag, "skipped a notification (${e.javaClass.simpleName})")
            }
        }
        for (list in grouped.values) list.sortByDescending { it.time }
        handles = acting
        _notes.value = grouped
        _messages.value = messages
        _posters.value += posting
    }

    private fun read(
        sbn: StatusBarNotification,
        users: UserManager,
        grouped: HashMap<String, MutableList<Note>>,
        messages: ArrayList<MessageNote>,
        acting: HashMap<String, NoteHandles>,
        posting: HashSet<String>,
    ) {
        val notification = sbn.notification
        // Skip the things that are not news: playback and other ongoing status, group wrappers.
        if (sbn.isOngoing || notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val owner = "${sbn.packageName}#${users.getSerialNumberForUser(sbn.user)}"
        val style = conversationLayout(notification)
        if (isMessage(notification, style)) {
            // The app counts as one that messages even when this notification has no text to show.
            posting += owner
            readMessage(sbn, owner, style)?.let { (message, handle) ->
                messages += message
                acting[sbn.key] = handle
            }
        }
        val title = notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        grouped.getOrPut(owner) { ArrayList() } += Note(sbn.key, title, text, sbn.postTime, notification.contentIntent)
    }

    companion object {
        private const val Tag = "NotificationService"
        private var instance: NotificationService? = null

        // Touched only on the main thread, where the listener's callbacks and the screens run.
        private var handles: Map<String, NoteHandles> = emptyMap()

        private val _notes = MutableStateFlow<Map<String, List<Note>>>(emptyMap())
        private val _messages = MutableStateFlow<List<MessageNote>>(emptyList())
        private val _posters = MutableStateFlow<Set<String>>(emptySet())
        private val _connected = MutableStateFlow(false)

        /** Current notifications by app owner key (`package#userSerial`), newest first. */
        val notes: StateFlow<Map<String, List<Note>>> = _notes

        /** Current notifications that apps marked as messages, from every app. */
        val messages: StateFlow<List<MessageNote>> = _messages

        /** Apps (owner keys) seen posting a message since the launcher started. */
        val posters: StateFlow<Set<String>> = _posters

        /** Whether the system has the service running, which it does only with access allowed. */
        val connected: StateFlow<Boolean> = _connected

        fun clear(notes: List<Note>) {
            val service = instance ?: return
            for (note in notes) {
                try {
                    service.cancelNotification(note.key)
                } catch (e: Exception) {
                    Log.w("NotificationService", "cannot clear ${note.key}", e)
                }
            }
        }

        /** Opens what tapping the notification would; false when there is nothing to open. */
        fun open(key: String): Boolean {
            val intent = handles[key]?.open ?: return false
            return try {
                intent.send(null, 0, null, null, null, null, foregroundStart())
                true
            } catch (e: Exception) {
                Log.w(Tag, "content intent failed (${e.javaClass.simpleName})")
                false
            }
        }

        /**
         * Lets the app's screen open from a tap here. Since Android 14 an app in the background
         * may only open a screen through a pending intent when the app in front, which sends
         * it, says so; the launcher is in front whenever the owner taps.
         */
        @Suppress("DEPRECATION")
        private fun foregroundStart(): Bundle? = when {
            Build.VERSION.SDK_INT >= 36 -> ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS).toBundle()
            Build.VERSION.SDK_INT >= 34 -> ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle()
            else -> null
        }

        /** Fires the app's own mark-as-read action once; false when it offers none or it fails. */
        fun markRead(key: String): Boolean {
            val action = handles[key]?.markRead ?: return false
            return try {
                action.actionIntent.send()
                true
            } catch (e: Exception) {
                Log.w(Tag, "mark-as-read action failed (${e.javaClass.simpleName})")
                false
            }
        }

        /**
         * Hands [text] to the reply action the app put on its notification [key], once. This is
         * the launcher's only way to send anything, and only the send control on a conversation
         * calls it, on the owner's tap. It never retries: a failure is reported, not repeated.
         */
        fun reply(key: String, text: String): ReplyResult {
            if (text.isBlank()) return ReplyResult.Failed
            val service = instance ?: return ReplyResult.Gone
            val handle = handles[key] ?: return ReplyResult.Gone
            val action = handle.reply ?: return ReplyResult.Gone
            val input = handle.replyInput ?: return ReplyResult.Gone
            val filled = Intent()
            RemoteInput.addResultsToIntent(action.remoteInputs, filled, Bundle().apply { putCharSequence(input.resultKey, text) })
            RemoteInput.setResultsSource(filled, RemoteInput.SOURCE_FREE_FORM_INPUT)
            return try {
                action.actionIntent.send(service, 0, filled)
                ReplyResult.Sent
            } catch (e: PendingIntent.CanceledException) {
                ReplyResult.Gone
            } catch (e: Exception) {
                Log.w(Tag, "reply action failed (${e.javaClass.simpleName})")
                ReplyResult.Failed
            }
        }
    }
}
