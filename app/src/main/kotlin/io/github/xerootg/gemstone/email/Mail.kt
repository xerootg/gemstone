package io.github.xerootg.gemstone.email

import android.accounts.AccountManager
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Process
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
import io.github.xerootg.gemstone.apps.launchApp
import io.github.xerootg.gemstone.data.AppEntry
import io.github.xerootg.gemstone.data.NotificationService

private const val Tag = "Mail"

/** Android's account type for Google accounts, which Gmail reads its accounts from. */
const val GOOGLE_ACCOUNT_TYPE = "com.google"

/**
 * The email page as it stands now: the saved [accounts], new mail by app [counts], the mail
 * apps installed in the owner's own profile ([installed], by package), the app shortcut each
 * Gmail-style account has in its app ([appShortcuts], by account id), and whether notification
 * [access] is allowed and the listener [connected]. [known] is false until the apps list has
 * arrived, so nothing is greyed before it is known to be missing.
 */
class MailView(
    val accounts: List<MailAccount>,
    val counts: Map<String, AppMail>,
    val installed: Map<String, AppEntry>,
    val appShortcuts: Map<String, String>,
    val access: Boolean,
    val connected: Boolean,
    val known: Boolean,
) {
    val shown: List<MailAccount> get() = accounts.filter { !it.hidden }

    fun count(account: MailAccount): Int = account.key?.let { counts[account.pkg]?.byAccount?.get(it) } ?: 0

    /**
     * New mail across every account shown, and mail naming no account, except in an app whose
     * every account is hidden: hiding them all means its mail is not wanted on home.
     */
    val total: Int
        get() {
            val allHidden = accounts.groupBy { it.pkg }.filterValues { own -> own.all { it.hidden } }.keys
            return shown.sumOf(::count) + counts.filterKeys { it !in allHidden }.values.sumOf { it.unnamed }
        }

    fun label(pkg: String): String = installed[pkg]?.label?.lowercase() ?: MailApp.of(pkg).label

    /** Why [account] cannot be opened, once known: its app is not installed. */
    fun missing(account: MailAccount): String? = if (known && account.pkg !in installed) "${label(account.pkg)} is not installed" else null

    fun limit(account: MailAccount): String? = limitLine(account, label(account.pkg), account.id in appShortcuts)
}

/**
 * The email page's state, read again as anything in it changes and each time the launcher comes
 * back to the front, as notification access and the apps' shortcuts change elsewhere.
 */
@Composable
fun rememberMail(app: GemApp): MailView {
    val context = LocalContext.current
    val accounts by app.mail.accounts.collectAsState()
    val notes by NotificationService.mail.collectAsState()
    val connected by NotificationService.connected.collectAsState()
    val apps by app.apps.apps.collectAsState()
    val changed by app.shortcuts.changed.collectAsState()
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    val installed = remember(apps) {
        apps.filter { it.user == Process.myUserHandle() }.distinctBy { it.component.packageName }.associateBy { it.component.packageName }
    }
    val counts = remember(notes) { mailCounts(notes) }
    val shortcuts = remember(accounts, installed, changed, resumes) { accountShortcuts(app, accounts, installed) }
    val granted = remember(connected, resumes) {
        connected || NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    }
    return remember(accounts, counts, installed, shortcuts, granted, connected) {
        MailView(accounts, counts, installed, shortcuts, granted, connected, known = apps.isNotEmpty())
    }
}

/**
 * The shortcut an app lists for each of its accounts, by account id: one whose label is the
 * account as the app names it. Only apps that open accounts by their own shortcuts are asked,
 * and only while the launcher is the home app, as Android shows shortcuts to no other.
 */
private fun accountShortcuts(app: GemApp, accounts: List<MailAccount>, installed: Map<String, AppEntry>): Map<String, String> =
    accounts.filter { it.app.opensAccount == MailApp.Opening.ByAppShortcut }.groupBy { it.pkg }.flatMap { (pkg, own) ->
        val offered = installed[pkg]?.let(app.shortcuts::offered).orEmpty()
        own.mapNotNull { account ->
            offered.firstOrNull { info ->
                listOf(info.shortLabel, info.longLabel).any { accountKey(it?.toString()) == account.key }
            }?.let { account.id to it.id }
        }
    }.toMap()

/**
 * Opens [account]'s inbox as closely as its app allows: the app's own shortcut for the account,
 * then the account's id handed to its inbox, then the app on whatever account it shows.
 */
fun openInbox(app: GemApp, context: Context, view: MailView, account: MailAccount) {
    val entry = view.installed[account.pkg] ?: return
    val shortcut = view.appShortcuts[account.id] ?: account.accountId
    if (shortcut != null && app.shortcuts.start(entry.key, shortcut)) return
    inboxIntent(account)?.let { if (start(context, it)) return }
    launchApp(app, entry)
}

/**
 * Opens the compose screen of [account]'s app, written from that account where the app lets the
 * launcher say so, to [address] when there is one. Falls back to the app's plain compose screen,
 * then to the app itself. The owner writes and sends there; the launcher sends nothing.
 */
fun writeFrom(app: GemApp, context: Context, view: MailView, account: MailAccount, address: String? = null) {
    if (start(context, composeIntent(account.pkg, account.accountId, address))) return
    if (account.accountId != null && start(context, composeIntent(account.pkg, null, address))) return
    view.installed[account.pkg]?.let { launchApp(app, it) }
}

/** The Google accounts this launcher may see: those the owner picked in the system's chooser. */
fun visibleGoogleAccounts(context: Context): List<String> = try {
    AccountManager.get(context).getAccountsByType(GOOGLE_ACCOUNT_TYPE).map { it.name }
} catch (e: Exception) {
    Log.w(Tag, "accounts unreadable (${e.javaClass.simpleName})")
    emptyList()
}

/** The system's chooser of Google accounts; the one picked becomes visible to this launcher. */
fun chooseGoogleAccount(): Intent =
    AccountManager.newChooseAccountIntent(null, null, arrayOf(GOOGLE_ACCOUNT_TYPE), null, null, null, null)

/**
 * The shortcut list of the app [pkg] (K-9 and Thunderbird offer one, listing their accounts), to
 * start for a result, or null when there is none: the app offers none yet, or the launcher is not
 * the home app, as Android lets only the home app start one this way.
 */
fun shortcutList(context: Context, pkg: String): android.content.IntentSender? = try {
    val launcherApps = context.getSystemService(LauncherApps::class.java)
    launcherApps.getShortcutConfigActivityList(pkg, Process.myUserHandle()).firstOrNull()
        ?.let(launcherApps::getShortcutConfigActivityIntent)
} catch (e: Exception) {
    Log.w(Tag, "no shortcut list (${e.javaClass.simpleName})")
    null
}

/**
 * The account a shortcut list handed back in [data], as (id, name), pinning its shortcut here so
 * it keeps working: the newer way, a request to pin the app's shortcut, whose id is the
 * account's; or the older way, a ready intent carrying the id.
 */
@Suppress("DEPRECATION")
fun shortcutListAccount(context: Context, data: Intent?): Pair<String, String>? {
    data ?: return null
    return try {
        val request = context.getSystemService(LauncherApps::class.java).getPinItemRequest(data)
        val info = request?.shortcutInfo
        if (info != null) {
            if (request.isValid) request.accept()
            val name = (info.shortLabel ?: info.longLabel)?.toString()?.trim().orEmpty()
            info.id to name
        } else {
            legacyShortcutAccount(data.getParcelableExtra(Intent.EXTRA_SHORTCUT_INTENT), data.getStringExtra(Intent.EXTRA_SHORTCUT_NAME))
        }
    } catch (e: Exception) {
        Log.w(Tag, "shortcut list answer unreadable (${e.javaClass.simpleName})")
        null
    }
}

private fun start(context: Context, intent: Intent): Boolean = try {
    context.startActivity(intent)
    true
} catch (e: Exception) {
    // The kind only: the intent can carry an address.
    Log.w(Tag, "would not start (${e.javaClass.simpleName})")
    false
}

/** Every app in the owner's own profile that writes mail: the packages that take a mail address. */
fun mailWriters(context: Context): Set<String> = try {
    context.packageManager.queryIntentActivities(Intent(Intent.ACTION_SENDTO, android.net.Uri.fromParts("mailto", "", null)), 0)
        .mapTo(HashSet()) { it.activityInfo.packageName }
} catch (e: Exception) {
    Log.w(Tag, "mail apps unreadable (${e.javaClass.simpleName})")
    emptySet()
}
