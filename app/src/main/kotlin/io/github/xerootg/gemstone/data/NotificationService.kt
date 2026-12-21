package io.github.xerootg.gemstone.data

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.UserManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import io.github.xerootg.gemstone.email.MailApp
import io.github.xerootg.gemstone.email.MailNote
import io.github.xerootg.gemstone.messaging.noteIsFor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class Note(val key: String, val title: String, val text: String, val time: Long)

/**
 * How a reply or mark-as-read went: handed to the app; impossible because its notification is
 * gone or now belongs to someone else; or refused.
 */
enum class ReplyResult { Sent, Gone, Failed }

/**
 * Keeps the current notifications grouped by app, so each app's row can carry its own, and
 * reads them for the messaging page. Only runs once the user has given the launcher
 * notification access. Everything it reads stays in memory: message text is never written to
 * disk or to the log.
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
        _mail.value = emptyList()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = publish()

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = publish()

    private fun publish() {
        val users = getSystemService(UserManager::class.java)
        val grouped = HashMap<String, MutableList<Note>>()
        val messages = ArrayList<MessageNote>()
        val posting = HashSet<String>()
        val mail = ArrayList<MailNote>()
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
            // The mail count reads it apart, so a failure in one leaves the other whole.
            try {
                read(sbn, users, grouped, messages, posting)
            } catch (e: Exception) {
                Log.w(Tag, "skipped a notification (${e.javaClass.simpleName})")
            }
            try {
                readMail(sbn, users)?.let(mail::add)
            } catch (e: Exception) {
                Log.w(Tag, "skipped a mail notification (${e.javaClass.simpleName})")
            }
        }
        for (list in grouped.values) list.sortByDescending { it.time }
        _notes.value = grouped
        _messages.value = messages
        _posters.value += posting
        _mail.value = mail
    }

    // Only the owner's own profile: the email page opens and lists the apps there, so mail from a
    // work profile would land on the wrong app's rows.
    private fun readMail(sbn: StatusBarNotification, users: UserManager): MailNote? =
        if (sbn.user != Process.myUserHandle()) null else mailNoteOf(sbn.packageName, sbn.notification, sbn.isOngoing) { ownerOf(sbn, users) }

    private fun read(
        sbn: StatusBarNotification,
        users: UserManager,
        grouped: HashMap<String, MutableList<Note>>,
        messages: ArrayList<MessageNote>,
        posting: HashSet<String>,
    ) {
        if (!isNews(sbn)) return
        val notification = sbn.notification
        val owner = ownerOf(sbn, users)
        // The app counts as one that messages, for the suggestions, only by its message
        // notifications, even one with no text to show. Every notification that says something
        // is read for the messaging page, which lists only those from the apps the owner chose.
        val style = conversationLayout(notification)
        if (isMessage(notification, style)) posting += owner
        readForInbox(sbn, owner, style)?.let { (message, _) -> messages += message }
        val title = notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        grouped.getOrPut(owner) { ArrayList() } += Note(sbn.key, title, text, sbn.postTime)
    }

    /**
     * False for the things that are not news: playback and other ongoing status, group wrappers,
     * and the launcher's own (paused playback, keeping items), which would otherwise be counted
     * against its own apps, such as the calculator, in the lists.
     */
    private fun isNews(sbn: StatusBarNotification): Boolean =
        !sbn.isOngoing && sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 &&
            !(sbn.packageName == packageName && sbn.user == Process.myUserHandle())

    private fun ownerOf(sbn: StatusBarNotification, users: UserManager): String =
        "${sbn.packageName}#${users.getSerialNumberForUser(sbn.user)}"

    /** The notification posted under [key] right now, asked of the system rather than remembered. */
    private fun current(key: String): StatusBarNotification? = try {
        getActiveNotifications(arrayOf(key))?.firstOrNull()
    } catch (e: Exception) {
        Log.w(Tag, "cannot read a notification (${e.javaClass.simpleName})")
        null
    }

    /**
     * The actions on the notification posted under [key] right now, read as the messaging page
     * reads it, only while it is still for the conversation [id] a page was opened for with the
     * name [who]. The identity and the actions come from one reading, so an action fired from
     * here cannot belong to whoever an app moved onto that notification in the meantime. One
     * that fails to read counts as gone.
     */
    private fun handlesFor(key: String, id: String, who: String): NoteHandles? = try {
        current(key)?.takeIf(::isNews)?.let { sbn ->
            readForInbox(sbn, ownerOf(sbn, getSystemService(UserManager::class.java)))
                ?.takeIf { (note, _) -> noteIsFor(note, id, who) }?.second
        }
    } catch (e: Exception) {
        Log.w(Tag, "cannot read a notification (${e.javaClass.simpleName})")
        null
    }

    companion object {
        private const val Tag = "NotificationService"
        // Touched only on the main thread, where the listener's callbacks and the screens run.
        private var instance: NotificationService? = null

        private val _notes = MutableStateFlow<Map<String, List<Note>>>(emptyMap())
        private val _messages = MutableStateFlow<List<MessageNote>>(emptyList())
        private val _posters = MutableStateFlow<Set<String>>(emptySet())
        private val _connected = MutableStateFlow(false)
        private val _mail = MutableStateFlow<List<MailNote>>(emptyList())

        /** Current notifications by app owner key (`package#userSerial`), newest first. */
        val notes: StateFlow<Map<String, List<Note>>> = _notes

        /**
         * Current notifications for the messaging page, from every app: those marked as messages,
         * and ordinary ones that say something. The page lists only the owner's chosen apps.
         */
        val messages: StateFlow<List<MessageNote>> = _messages

        /** Apps (owner keys) seen posting a message since the launcher started. */
        val posters: StateFlow<Set<String>> = _posters

        /** The current notifications from mail apps, by shape and account only, for the email page's counts. */
        val mail: StateFlow<List<MailNote>> = _mail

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
            val intent = instance?.current(key)?.notification?.contentIntent ?: return false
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

        /**
         * Fires the app's own mark-as-read action on notification [key] once, only while that
         * notification is still for the conversation [id] opened as [who].
         */
        fun markRead(key: String, id: String, who: String): ReplyResult {
            val action = instance?.handlesFor(key, id, who)?.markRead ?: return ReplyResult.Gone
            return try {
                action.actionIntent.send()
                ReplyResult.Sent
            } catch (e: PendingIntent.CanceledException) {
                ReplyResult.Gone
            } catch (e: Exception) {
                Log.w(Tag, "mark-as-read action failed (${e.javaClass.simpleName})")
                ReplyResult.Failed
            }
        }

        /**
         * Hands [text] to the reply action the app put on its notification [key], once. This is
         * the launcher's only way to send anything, and only the send control on a conversation
         * calls it, on the owner's tap. It never retries: a failure is reported, not repeated.
         * It refuses when the notification is no longer for the conversation [id] the page was
         * opened for as [who]: some apps reuse one notification for whoever wrote last.
         */
        fun reply(key: String, id: String, who: String, text: String): ReplyResult {
            if (text.isBlank()) return ReplyResult.Failed
            val service = instance ?: return ReplyResult.Gone
            val handle = service.handlesFor(key, id, who) ?: return ReplyResult.Gone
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

/**
 * What the email page counts of a notification [pkg] posted, when it comes from a mail app or is
 * marked as mail: its shape and the account it names, never who wrote or what. Group summaries
 * are read too, as some apps put a single message or a count there. [owner] is asked only for a
 * notification kept.
 */
internal fun mailNoteOf(pkg: String, notification: Notification, ongoing: Boolean, owner: () -> String): MailNote? {
    if (pkg !in MailApp.knownPackages && notification.category != Notification.CATEGORY_EMAIL) return null
    return MailNote(
        owner = owner(),
        account = notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
        category = notification.category,
        channel = notification.channelId,
        summary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0,
        number = notification.number,
        ongoing = ongoing,
    )
}
