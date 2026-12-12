package io.github.xerootg.gemstone.email

import android.content.Intent
import android.net.Uri

/**
 * The intent that opens [account]'s own inbox, or null when the launcher cannot name the account
 * to its app and opens the app as a whole instead. Only K-9 and Thunderbird take an account, by
 * the id their shortcut list handed over.
 */
fun inboxIntent(account: MailAccount): Intent? {
    val id = account.accountId ?: return null
    if (account.app.opensAccount != MailApp.Opening.ByAccountId) return null
    return Intent(MailApp.K9_SHORTCUT_ACTION)
        .setClassName(account.pkg, MailApp.K9_HOME)
        .putExtra(MailApp.K9_HOME_ACCOUNT, id)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
}

/**
 * The intent that opens the compose screen of the app [pkg], to [address] when there is one.
 * K-9 and Thunderbird write from the account [accountId] when it is known; every other app is
 * handed the address alone and writes from whichever account it chooses. Nothing is sent: the
 * owner writes and sends in the app.
 */
fun composeIntent(pkg: String, accountId: String?, address: String?): Intent {
    val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", address?.trim().orEmpty(), null))
    val app = MailApp.of(pkg)
    if (app.picksSender && accountId != null) {
        intent.setClassName(pkg, MailApp.K9_COMPOSE).putExtra(MailApp.K9_COMPOSE_ACCOUNT, accountId)
    } else {
        intent.setPackage(pkg)
    }
    return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/**
 * Whether [id], from K-9's or Thunderbird's shortcut list, names one real account. Each account's
 * id is a UUID; the list's unified inbox, which no notification names and no compose screen can
 * write from, has the all-zero UUID, or in older versions a word.
 */
fun isAccountId(id: String?): Boolean {
    val uuid = id?.let { runCatching { java.util.UUID.fromString(it.trim()) }.getOrNull() } ?: return false
    return uuid.mostSignificantBits != 0L || uuid.leastSignificantBits != 0L
}

/**
 * The account a shortcut list handed back the older way, as a ready intent: the id K-9 and
 * Thunderbird put on it and the name shown for it. Null when the intent names no account.
 */
fun legacyShortcutAccount(shortcut: Intent?, name: String?): Pair<String, String>? {
    val id = shortcut?.getStringExtra(MailApp.K9_HOME_ACCOUNT)?.takeIf(::isAccountId) ?: return null
    return id to (name?.trim()?.takeIf { it.isNotEmpty() } ?: return null)
}

/**
 * The one line an account's row adds about what its app will not do: open this very account, or
 * write from it. [appShortcut] is whether the app lists its own shortcut for the account. Null
 * when the app does both.
 */
fun limitLine(account: MailAccount, appLabel: String, appShortcut: Boolean): String? = when (account.app.opensAccount) {
    MailApp.Opening.ByAccountId ->
        if (account.accountId == null) "add it from $appLabel's shortcut list to open this account and write from it" else null
    MailApp.Opening.ByAppShortcut ->
        if (appShortcut) "$appLabel picks the sender when writing" else "opens $appLabel on its last account, which picks the sender"
    MailApp.Opening.AppOnly -> "opens $appLabel on the account it has open, which picks the sender"
}

/**
 * The line a row adds when its account is told apart only by the name its app's notifications
 * show: in an app the page knows nothing about, or in K-9 or Thunderbird before the app has named
 * the account's id. Two accounts of one name there share their count. Null for any other.
 */
fun byNameLine(account: MailAccount): String? = if (account.ref == null) "counted by the name its notifications show" else null

/**
 * The entries offering to write from [accounts], in their order, as (title, account to write
 * from): "write from" each account whose app is told the sender, and, for the apps that pick the
 * sender themselves, one "write in" each app, saying so, rather than one per account that could
 * end up sending from another. [label] names an app by its package.
 */
fun writeEntries(accounts: List<MailAccount>, label: (String) -> String): List<Pair<String, MailAccount>> {
    val seen = HashSet<String>()
    return accounts.mapNotNull { account ->
        when {
            account.app.picksSender && account.accountId != null -> "write from ${account.name} · ${label(account.pkg)}" to account
            seen.add(account.pkg) -> "write in ${label(account.pkg)} · it picks the sender" to account
            else -> null
        }
    }
}
