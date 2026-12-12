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
 * The account a shortcut list handed back the older way, as a ready intent: the id K-9 and
 * Thunderbird put on it and the name shown for it. Null when the intent names no account.
 */
fun legacyShortcutAccount(shortcut: Intent?, name: String?): Pair<String, String>? {
    val id = shortcut?.getStringExtra(MailApp.K9_HOME_ACCOUNT)?.takeIf { it.isNotBlank() } ?: return null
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
