package io.github.xerootg.zunelauncher.data

import android.app.Notification
import android.app.PendingIntent
import android.os.UserManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class Note(val key: String, val title: String, val text: String, val time: Long, val open: PendingIntent?)

/**
 * Keeps the current notifications grouped by app, so each app's row can carry its own.
 * Only runs once the user has given the launcher notification access.
 */
class NotificationService : NotificationListenerService() {
    override fun onListenerConnected() {
        instance = this
        publish()
    }

    override fun onListenerDisconnected() {
        instance = null
        _notes.value = emptyMap()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = publish()

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = publish()

    private fun publish() {
        val users = getSystemService(UserManager::class.java)
        val grouped = HashMap<String, MutableList<Note>>()
        val active = try {
            activeNotifications
        } catch (e: Exception) {
            Log.w("NotificationService", "cannot read notifications", e)
            return
        }
        for (sbn in active) {
            val notification = sbn.notification
            // Skip the things that are not news: playback and other ongoing status, group wrappers.
            if (sbn.isOngoing || notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
            val title = notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val text = notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            if (title.isBlank() && text.isBlank()) continue
            val owner = "${sbn.packageName}#${users.getSerialNumberForUser(sbn.user)}"
            grouped.getOrPut(owner) { ArrayList() } += Note(sbn.key, title, text, sbn.postTime, notification.contentIntent)
        }
        for (list in grouped.values) list.sortByDescending { it.time }
        _notes.value = grouped
    }

    companion object {
        private var instance: NotificationService? = null
        private val _notes = MutableStateFlow<Map<String, List<Note>>>(emptyMap())

        /** Current notifications by app owner key (`package#userSerial`), newest first. */
        val notes: StateFlow<Map<String, List<Note>>> = _notes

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
    }
}
