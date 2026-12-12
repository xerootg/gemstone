package io.github.xerootg.gemstone.email

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import android.accounts.AccountManager
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.apps.launchApp
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.home.QuickHeading
import io.github.xerootg.gemstone.messaging.openNotificationAccess
import io.github.xerootg.gemstone.messaging.requestListenerRebind
import io.github.xerootg.gemstone.music.ListHeading
import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.MenuAction
import io.github.xerootg.gemstone.ui.OverlayState
import io.github.xerootg.gemstone.ui.scrollBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The owner's mail accounts across their mail apps, grouped by app, each with how much mail is
 * new and opening that account's inbox as closely as its app allows. Counts come from the mail
 * notifications up now, so each says "new since cleared", never an inbox's unread count. Holding
 * an account writes from it, renames, hides, moves or removes it. Accounts the notifications name
 * join by themselves; more are added from the system's list of Google accounts, from K-9's and
 * Thunderbird's own shortcut lists, or by hand. Nothing about any mail is read or kept: only how
 * many notifications there are and which account each names.
 */
@Composable
fun EmailScreen(app: GemApp, open: (Screen) -> Unit) {
    val context = LocalContext.current
    val overlay = LocalOverlay.current
    val scope = rememberCoroutineScope()
    val view = rememberMail(app)
    val gmail = MailApp.Gmail.packages.first()
    // Google accounts this launcher may already see join as Gmail's, once Gmail is known installed.
    // The system's account list is asked off the main thread, as it is a call to another process.
    LaunchedEffect(gmail in view.installed) {
        if (gmail in view.installed) app.mail.discover(withContext(Dispatchers.IO) { visibleGoogleAccounts(context) }.map { FoundAccount(gmail, it) })
    }
    val pickGoogle = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)?.let { app.mail.add(gmail, null, it) }
    }
    // Which app's shortcut list is open, for its answer to land in the right app, kept should the
    // launcher be recreated while the list is open.
    var listing by rememberSaveable { mutableStateOf<String?>(null) }
    val pickListed = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val pkg = listing ?: return@rememberLauncherForActivityResult
        shortcutListAccount(context, result.data)?.let { (id, name) -> app.mail.add(pkg, null, name, accountId = id) }
    }
    val saved by app.mail.appOrder.collectAsState()
    val folded by app.mail.folded.collectAsState()
    val packages = appOrder(saved, pagePackages(view))
    // The apps' shortcut lists are asked again only as the apps or the home app may have changed:
    // when the apps list changes and each time the launcher comes back to the front.
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    val listers by produceState(emptyMap<String, Boolean>(), view.installed, resumes) {
        val packages = listOf(MailApp.K9, MailApp.Thunderbird).flatMap { it.packages }.filter { it in view.installed }
        value = withContext(Dispatchers.IO) { packages.associateWith { shortcutList(context, it) != null } }
    }

    GemScreen("email") {
        val list = rememberLazyListState()
        LazyColumn(Modifier.fillMaxSize().scrollBar(list), list, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            // Without the notifications there is nothing to count; the accounts still open.
            val access = when {
                !view.access -> Triple("allow notification access", "the counts here come from mail notifications; without access every account shows no count") {
                    openNotificationAccess(context)
                }
                !view.connected -> Triple("waiting for the system", "access is allowed, but the system has not started reading notifications yet. tap to ask it again") {
                    requestListenerRebind(context)
                }
                else -> null
            }
            if (access != null) {
                item(key = "access") { GemRow(access.first, detail = access.second, detailLines = AllLines, onClick = access.third) }
            }
            for (pkg in packages) {
                appGroup(app, view, overlay, open, packages, pkg, pkg in folded)
            }
            val hidden = view.accounts.filter { it.hidden }
            if (hidden.isNotEmpty()) {
                heading("h:hidden", "hidden")
                for (account in hidden) {
                    item(key = "a" + account.id) {
                        GemRow(
                            account.name,
                            detail = "hidden from this page and home's count · ${view.label(account.pkg)}",
                            detailLines = AllLines,
                            titleColor = LocalPalette.current.faint,
                            onLongClick = { overlay.show(account.name, hiddenMenu(app, view, account)) },
                        ) { overlay.show(account.name, hiddenMenu(app, view, account)) }
                    }
                }
            }
            heading("h:add", "add")
            item(key = "add") {
                GemRow("add an account", detail = "an app, and the account as it names it", detailLines = AllLines) {
                    open(Screen.MailAccountForm(null))
                }
            }
            if (gmail in view.installed) {
                item(key = "google") {
                    GemRow(
                        "find google accounts",
                        detail = "pick an account gmail uses from the system's list; only the one picked is shown to the launcher",
                        detailLines = AllLines,
                    ) { pickGoogle.launch(chooseGoogleAccount()) }
                }
            }
            for ((pkg, offered) in listers) {
                item(key = "list$pkg") {
                    val label = view.label(pkg)
                    val why = when {
                        offered -> null
                        !app.shortcuts.available -> "only while gemstone is the home app"
                        else -> "$label offers no shortcut list right now"
                    }
                    GemRow(
                        "add from $label",
                        enabled = why == null,
                        titleColor = if (why != null) LocalPalette.current.faint else Color.Unspecified,
                        detail = why ?: "pick an account in $label's shortcut list; it then opens that account and writes from it",
                        detailLines = AllLines,
                    ) {
                        // Asked again for a list that answers now, off the main thread like the
                        // first ask, since it is a call to the system.
                        scope.launch {
                            val fresh = withContext(Dispatchers.IO) { shortcutList(context, pkg) } ?: return@launch
                            listing = pkg
                            pickListed.launch(IntentSenderRequest.Builder(fresh).build())
                        }
                    }
                }
            }
        }
    }
}

/**
 * The apps the page lists by default, each once: the known mail apps installed or holding an
 * account, in their order, then any other holding an account shown or, installed, holding only
 * hidden accounts or notifying about mail, by name. One installed whose accounts are all hidden
 * keeps its group, so its line that its mail is not counted and its heading stay reachable.
 */
private fun pagePackages(view: MailView): List<String> {
    val withAccounts = view.shown.map { it.pkg }
    val known = MailApp.knownPackages.filter { it in view.installed || it in withAccounts }
    val allHidden = view.accounts.map { it.pkg }.filter { it in view.installed && view.allHidden(it) }
    val notifying = view.counts.keys.filter { it in view.installed }
    return known + (withAccounts + allHidden + notifying).filter { it !in known }.distinct().sortedBy(view::label)
}

private fun LazyListScope.heading(key: String, text: String) {
    item(key = key) { Box(Modifier.semantics { heading() }) { ListHeading(text) } }
}

/**
 * One app's heading and rows: its accounts shown, its mail no account takes, or a line that none
 * is known yet. The heading folds the group away, showing its count while folded, and holding it
 * moves the group among the [packages] on the page.
 */
private fun LazyListScope.appGroup(
    app: GemApp,
    view: MailView,
    overlay: OverlayState,
    open: (Screen) -> Unit,
    packages: List<String>,
    pkg: String,
    folded: Boolean,
) {
    val label = view.label(pkg)
    item(key = "h/$pkg") {
        val count = view.appTotal(pkg).takeIf { folded && it > 0 }
        QuickHeading(label, count, folded, { app.mail.toggleFolded(pkg) }) {
            overlay.show(label, groupMenu(app, view, packages, pkg))
        }
    }
    if (folded) return
    val accounts = view.shown.filter { it.pkg == pkg }
    for (account in accounts) {
        item(key = "a" + account.id) {
            val context = LocalContext.current
            val missing = view.missing(account)
            val menu = { overlay.show(account.name, accountMenu(app, context, view, account, open)) }
            GemRow(
                account.name,
                detail = listOfNotNull(missing ?: newSinceClearedLine(view.count(account)), view.limit(account).takeIf { missing == null }).joinToString(" · "),
                detailLines = AllLines,
                titleColor = if (missing != null) LocalPalette.current.faint else Color.Unspecified,
                onLongClick = menu,
            ) { if (missing != null) menu() else openInbox(app, context, view, account) }
        }
    }
    val unnamed = view.unmatched(pkg)
    val entry = view.installed[pkg]
    val noneSaved = view.accounts.none { it.pkg == pkg }
    val hidden = view.allHidden(pkg)
    if (entry != null && (noneSaved || hidden || unnamed > 0)) {
        item(key = "app$pkg") {
            // With no account saved, everything the app notifies about is this row's; with every
            // account hidden, none of it is counted.
            val count = newSinceClearedLine(unnamed)
            GemRow(
                if (accounts.isEmpty()) label else "more in $label",
                detail = when {
                    hidden -> "every account in $label is hidden, so its mail is not counted"
                    noneSaved -> "$count · no account found yet: one shows once $label notifies about it, or add it below"
                    else -> "$count · the notifications name no account saved here"
                },
                detailLines = AllLines,
                onLongClick = { overlay.show(label, listOf(MenuAction("app info") { app.apps.openInfo(entry) })) },
            ) { launchApp(app, entry) }
        }
    }
}

/** An app group's hold menu: move it among the groups on the page, and the app's info. */
private fun groupMenu(app: GemApp, view: MailView, packages: List<String>, pkg: String): List<MenuAction> {
    val entry = view.installed[pkg]
    return listOfNotNull(
        MenuAction("move up", blocked = if (packages.firstOrNull() == pkg) "already first" else null) { app.mail.moveApp(packages, pkg, -1) },
        MenuAction("move down", blocked = if (packages.lastOrNull() == pkg) "already last" else null) { app.mail.moveApp(packages, pkg, 1) },
        entry?.let { MenuAction("app info") { app.apps.openInfo(it) } },
    )
}

/**
 * An account's hold menu: write from it (or in its app, where the app picks the sender), rename,
 * hide, move among its app's accounts on the page, remove, and the app's info.
 */
private fun accountMenu(app: GemApp, context: Context, view: MailView, account: MailAccount, open: (Screen) -> Unit): List<MenuAction> {
    val missing = view.missing(account)
    // Moves count only the accounts shown, so a hidden one is never a step that changes nothing.
    val same = view.shown.filter { it.pkg == account.pkg }.map { it.id }
    val entry = view.installed[account.pkg]
    val (write, _) = writeEntries(listOf(account), view::label).single()
    return listOfNotNull(
        MenuAction(write, blocked = missing) { writeFrom(app, context, view, account) },
        MenuAction("rename") { open(Screen.MailAccountForm(account.id)) },
        MenuAction("hide") { app.mail.setHidden(account.id, true) },
        MenuAction("move up", blocked = if (same.firstOrNull() == account.id) "already first" else null) { app.mail.move(account.id, -1, among = same) },
        MenuAction("move down", blocked = if (same.lastOrNull() == account.id) "already last" else null) { app.mail.move(account.id, 1, among = same) },
        MenuAction("remove") { remove(app, view, account) },
        entry?.let { MenuAction("app info") { app.apps.openInfo(it) } },
    )
}

private fun hiddenMenu(app: GemApp, view: MailView, account: MailAccount): List<MenuAction> = listOf(
    MenuAction("show again") { app.mail.setHidden(account.id, false) },
    MenuAction("remove") { remove(app, view, account) },
)

/**
 * Removes [account], letting go of the app's shortcut for it the page had pinned: asked of every
 * app that opens accounts by their ids, as the page's [account] holds its id only while the app
 * still offers it.
 */
private fun remove(app: GemApp, view: MailView, account: MailAccount) {
    app.mail.remove(account.id)
    if (account.app.opensAccount == MailApp.Opening.ByAccountId) view.installed[account.pkg]?.let { app.keepShortcutsPinned(it.key) }
}
