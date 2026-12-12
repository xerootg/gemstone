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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.apps.launchApp
import io.github.xerootg.gemstone.data.AppEntry
import io.github.xerootg.gemstone.data.NotificationService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val Tag = "Mail"

/** Android's account type for Google accounts, which Gmail reads its accounts from. */
const val GOOGLE_ACCOUNT_TYPE = "com.google"

/**
 * The email page as it stands now: the saved [accounts], new mail by app [counts], the mail
 * apps installed in the owner's own profile ([installed], by package), the app shortcut each
 * Gmail-style account has in its app ([appShortcuts], by account id), and whether notification
 * [access] is allowed and the listener [connected]. [known] is false until the apps list has
 * arrived, so nothing is greyed before it is known to be missing. The accounts come through
 * [verified], so an app's id the app no longer offers is never used.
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

    private val splits: Map<String, MailSplit> by lazy {
        (accounts.map { it.pkg } + counts.keys).toSet().associateWith { pkg -> splitMail(accounts.filter { it.pkg == pkg }, counts[pkg]) }
    }

    private fun splitOf(pkg: String): MailSplit = splits[pkg] ?: MailSplit(emptyMap(), 0)

    fun count(account: MailAccount): Int = splitOf(account.pkg).byRow[account.id] ?: 0

    /**
     * New mail in the app [pkg] that no saved account takes: mail naming no account, and mail
     * naming one not saved, as an account in another app may name one the owner never added.
     */
    fun unmatched(pkg: String): Int = splitOf(pkg).rest

    /** Whether the app [pkg] has saved accounts and every one is hidden: its mail is then not wanted. */
    fun allHidden(pkg: String): Boolean = accounts.filter { it.pkg == pkg }.let { own -> own.isNotEmpty() && own.all { it.hidden } }

    /** New mail in the app [pkg] on the page: its accounts shown and what no account takes, none when [allHidden]. */
    fun appTotal(pkg: String): Int = if (allHidden(pkg)) 0 else shown.filter { it.pkg == pkg }.sumOf(::count) + unmatched(pkg)

    /** New mail across the page, for home's count: every app's [appTotal]. */
    val total: Int get() = (accounts.map { it.pkg } + counts.keys).toSet().sumOf(::appTotal)

    /**
     * The app's name as the page shows it: its own when installed, else the known app's, else
     * its package, so two missing apps never share a heading.
     */
    fun label(pkg: String): String = installed[pkg]?.label?.lowercase() ?: MailApp.of(pkg).takeIf { it != MailApp.Other }?.label ?: pkg

    /** Why [account] cannot be opened, once known: its app is not installed. */
    fun missing(account: MailAccount): String? = if (known && account.pkg !in installed) "${label(account.pkg)} is not installed" else null

    fun limit(account: MailAccount): String? =
        listOfNotNull(limitLine(account, label(account.pkg), account.id in appShortcuts), byNameLine(account)).joinToString(" · ").ifEmpty { null }
}

/** One app's new mail shared out: [byRow] by saved account's row id, and [rest], what none takes. */
class MailSplit(val byRow: Map<String, Int>, val rest: Int)

/**
 * Shares out one app's new [mail] among its saved accounts [own], each by its identity: the
 * mail of each identity goes to the account holding it, and sums there. Mail the app gives no
 * identity for goes by the name it shows, to the one account of that name; so does an identity's
 * mail when no account holds it yet but one is told by that name alone, until the page ties the
 * two. What no account takes, or two could, is the [MailSplit.rest].
 */
fun splitMail(own: List<MailAccount>, mail: AppMail?): MailSplit {
    mail ?: return MailSplit(emptyMap(), 0)
    val byRow = HashMap<String, Int>()
    var rest = mail.unnamed
    val held = own.mapNotNull { account -> account.ref?.let { it to account } }.toMap()
    val loose = own.filter { it.ref == null }
    for ((ref, count) in mail.byAccount) {
        val row = held[ref] ?: mail.names[ref]?.let { name -> loose.filter { it.key == name }.singleOrNull() }
        if (row != null) byRow.merge(row.id, count, Int::plus) else rest += count
    }
    for ((name, count) in mail.byName) {
        val row = own.filter { it.key == name }.let { named -> named.filter { it.ref == null }.singleOrNull() ?: named.singleOrNull() }
        if (row != null) byRow.merge(row.id, count, Int::plus) else rest += count
    }
    return MailSplit(byRow, rest)
}

/**
 * The accounts with each app's id kept only where the app still offers it: in K-9 and
 * Thunderbird, an account's id is used to open it and write from it only while the app lists a
 * shortcut by that id, here [current] by package. An id the app no longer offers, as after it was
 * set up again, or any while that cannot be asked ([current] null), is left off, and the row asks
 * for the account to be picked from the app's shortcut list again. The account keeps its identity.
 */
fun verified(accounts: List<MailAccount>, current: Map<String, Set<String>>?): List<MailAccount> = accounts.map { account ->
    val id = account.accountId ?: return@map account
    if (account.app.opensAccount != MailApp.Opening.ByAccountId || current?.get(account.pkg)?.contains(id) == true) account
    else account.copy(accountId = null, accountRef = account.ref)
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
    // Asked of the system off the main thread, as home reads this page's state for its count too.
    val shortcuts by produceState(emptyMap<String, String>(), accounts, installed, changed, resumes) {
        value = withContext(Dispatchers.IO) { accountShortcuts(app, accounts, installed) }
    }
    // Cleared first, so no account opens or writes from an id that is no longer checked meanwhile.
    val current by produceState<Map<String, Set<String>>?>(null, accounts, installed, changed, resumes) {
        value = null
        value = withContext(Dispatchers.IO) { pickedShortcuts(app, accounts, installed) }
    }
    val checked = remember(accounts, current) { verified(accounts, current) }
    val granted = remember(connected, resumes) {
        connected || NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    }
    return remember(checked, counts, installed, shortcuts, granted, connected) {
        MailView(checked, counts, installed, shortcuts, granted, connected, known = apps.isNotEmpty())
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
 * The shortcut ids K-9 and Thunderbird offer now, by package, for the apps holding a picked
 * account: the shortcuts pinned here from their shortcut lists among them. Null when they cannot
 * be asked, as while the launcher is not the home app.
 */
private fun pickedShortcuts(app: GemApp, accounts: List<MailAccount>, installed: Map<String, AppEntry>): Map<String, Set<String>>? {
    val packages = accounts.filter { it.accountId != null && it.app.opensAccount == MailApp.Opening.ByAccountId }.map { it.pkg }.toSet()
    if (packages.isEmpty()) return emptyMap()
    return packages.mapNotNull { pkg -> installed[pkg]?.let { entry -> pkg to (app.shortcuts.ids(entry).getOrNull() ?: return null) } }.toMap()
}

/**
 * Opens [account]'s inbox as closely as its app allows: the app's own shortcut for the account,
 * then the account's id handed to its inbox, then the app on whatever account it shows.
 */
fun openInbox(app: GemApp, context: Context, view: MailView, account: MailAccount) = withCurrent(app, view, account) { now ->
    val entry = view.installed[now.pkg] ?: return@withCurrent
    val shortcut = view.appShortcuts[now.id] ?: now.accountId
    if (shortcut != null && app.shortcuts.start(entry.key, shortcut)) return@withCurrent
    inboxIntent(now)?.let { if (start(context, it)) return@withCurrent }
    launchApp(app, entry)
}

/**
 * Opens the compose screen of [account]'s app, written from that account where the app lets the
 * launcher say so, to [address] when there is one. Falls back to the app's plain compose screen,
 * then to the app itself. The owner writes and sends there; the launcher sends nothing.
 */
fun writeFrom(app: GemApp, context: Context, view: MailView, account: MailAccount, address: String? = null) = withCurrent(app, view, account) { now ->
    if (start(context, composeIntent(now.pkg, now.accountId, address))) return@withCurrent
    if (now.accountId != null && start(context, composeIntent(now.pkg, null, address))) return@withCurrent
    view.installed[now.pkg]?.let { launchApp(app, it) }
}

/**
 * Runs [then] on the main thread with [account] as saved now, its app id kept only while the app
 * still offers a shortcut with it, as [verified] checks the page's. A menu left open holds an
 * older copy, whose id may since have been forgotten, or dropped by the app, and would then open,
 * or write from, the app's default account. The app's shortcuts are asked off the main thread.
 */
private fun withCurrent(app: GemApp, view: MailView, account: MailAccount, then: (MailAccount) -> Unit) {
    CoroutineScope(Dispatchers.Main.immediate).launch {
        then(withContext(Dispatchers.IO) {
            val now = app.mail.accounts.value.firstOrNull { it.id == account.id } ?: account.copy(accountId = null, accountRef = null)
            val entry = view.installed[now.pkg]
            if (now.accountId == null || entry == null) now
            else verified(listOf(now), app.shortcuts.ids(entry).getOrNull()?.let { mapOf(now.pkg to it) }).single()
        })
    }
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
 * account's; or the older way, a ready intent carrying the id. Null for anything but one real
 * account, such as the list's unified inbox.
 */
@Suppress("DEPRECATION")
fun shortcutListAccount(context: Context, data: Intent?): Pair<String, String>? {
    data ?: return null
    return try {
        val request = context.getSystemService(LauncherApps::class.java).getPinItemRequest(data)
        val info = request?.shortcutInfo
        if (info != null) {
            if (!isAccountId(info.id)) return null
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
