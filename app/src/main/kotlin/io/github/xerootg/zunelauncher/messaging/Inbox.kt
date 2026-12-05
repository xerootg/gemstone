package io.github.xerootg.zunelauncher.messaging

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.provider.Telephony
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.data.AppEntry
import io.github.xerootg.zunelauncher.data.NotificationService

/**
 * What the messaging pages show, gathered in one place. [access] is notification access;
 * without it there are no conversations, but the chosen apps still are. [saved] is whether the
 * owner has chosen apps; until then [chosen] holds the suggestions. [apps] has one entry per
 * app and user, in the apps list's order.
 */
class Inbox(
    val access: Boolean,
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
fun rememberInbox(app: ZuneApp): Inbox {
    val context = LocalContext.current
    val connected by NotificationService.connected.collectAsState()
    val notes by NotificationService.messages.collectAsState()
    val posters by NotificationService.posters.collectAsState()
    val installed by app.apps.apps.collectAsState()
    // A package can have several launcher activities; the first stands for it.
    val apps = remember(installed) { installed.distinctBy { it.owner } }
    // Asked again when the apps change, which is when a new default could have been installed.
    val sms = remember(installed) { Telephony.Sms.getDefaultSmsPackage(context) }
    val suggested = remember(apps, sms, posters) { suggestedApps(apps.map { it.owner }, sms, posters) }
    val saved = app.prefs.messagingApps
    val chosen = saved ?: suggested
    val conversations = remember(notes, chosen) { conversationsOf(notes, chosen) }
    // Read on every recomposition as well, so a grant the service has not yet noticed counts.
    val access = connected || NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    return Inbox(access, saved != null, chosen, suggested, conversations, apps)
}

/** The system screen where the owner allows or stops notification access. */
fun openNotificationAccess(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        Log.w("Inbox", "no notification access screen", e)
    }
}
