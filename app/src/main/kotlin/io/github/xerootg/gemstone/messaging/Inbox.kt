package io.github.xerootg.gemstone.messaging

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Process
import android.provider.Settings
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.data.AppEntry
import io.github.xerootg.gemstone.data.NotificationService

/**
 * What the messaging pages show, gathered in one place. [access] is notification access;
 * without it there are no conversations, but the chosen apps still are. [connected] is whether
 * the system has the listener running, which it can lag behind a grant or drop. [saved] is whether the
 * owner has chosen apps; until then [chosen] holds the suggestions. [apps] has one entry per
 * app and user, in the apps list's order.
 */
class Inbox(
    val access: Boolean,
    val connected: Boolean,
    val saved: Boolean,
    val chosen: Set<String>,
    val suggested: Set<String>,
    val conversations: List<Conversation>,
    val apps: List<AppEntry>,
) {
    private val byOwner = apps.associateBy { it.owner }

    fun app(owner: String): AppEntry? = byOwner[owner]

    fun find(id: String): Conversation? = conversations.firstOrNull { it.id == id }

    /** The chosen apps that are installed, in the apps list's order. */
    val chosenApps: List<AppEntry> get() = apps.filter { it.owner in chosen }
}

@Composable
fun rememberInbox(app: GemApp): Inbox {
    val context = LocalContext.current
    val connected by NotificationService.connected.collectAsState()
    val notes by NotificationService.messages.collectAsState()
    val posters by NotificationService.posters.collectAsState()
    val installed by app.apps.apps.collectAsState()
    // Access and the default text-message app are changed in system settings, so both are read
    // again each time the launcher comes back to the front, and when the apps change.
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    // A package can have several launcher activities; the first stands for it.
    val apps = remember(installed) { installed.distinctBy { it.owner } }
    val sms = remember(installed, resumes) { Telephony.Sms.getDefaultSmsPackage(context) }
    val smsOwner = remember(apps, sms) { apps.firstOrNull { it.component.packageName == sms && it.user == Process.myUserHandle() }?.owner }
    val suggested = remember(apps, smsOwner, posters) { suggestedApps(apps.map { it.owner }, smsOwner, posters) }
    val saved = app.prefs.messagingApps
    val chosen = saved ?: suggested
    val conversations = remember(notes, chosen, saved) { conversationsOf(notes, chosen, saved.orEmpty()) }
    // A grant the service has not yet noticed still counts as access.
    val granted = remember(connected, resumes) {
        connected || NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    }
    return remember(granted, connected, saved, chosen, suggested, conversations, apps) {
        Inbox(granted, connected, saved != null, chosen, suggested, conversations, apps)
    }
}

/**
 * Asks the system to start the listener again, for when access is allowed but it is not
 * running. The system decides whether and when; nothing here waits for it.
 */
fun requestListenerRebind(context: Context) {
    try {
        NotificationListenerService.requestRebind(ComponentName(context, NotificationService::class.java))
    } catch (e: Exception) {
        Log.w("Inbox", "rebind refused (${e.javaClass.simpleName})")
    }
}

/** The system screen where the owner allows or stops notification access. */
fun openNotificationAccess(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        Log.w("Inbox", "no notification access screen", e)
    }
}
