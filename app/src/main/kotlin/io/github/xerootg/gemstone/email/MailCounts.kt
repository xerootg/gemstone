package io.github.xerootg.gemstone.email

import io.github.xerootg.gemstone.messaging.countWord

/**
 * New mail in one app, counted from the notifications it has up: by account ([byAccount], keyed
 * by [accountKey] of the name the app gives it) and, for mail that names no account, [unnamed].
 * It is what the app is notifying about, so it means "new since the notifications were last
 * cleared", not the inbox's unread count.
 */
data class AppMail(val byAccount: Map<String, Int>, val unnamed: Int) {
    val total: Int get() = byAccount.values.sum() + unnamed
}

/** How an account's name is compared: as the app gives it, trimmed and in lower case. Null when blank. */
fun accountKey(name: String?): String? = name?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

/**
 * How many messages K-9 and Thunderbird list on an account's summary before they count the rest
 * as a number: their summary shows the newest five and puts the number of messages past those on
 * itself, so a summary carrying a number stands for that many more than five.
 */
const val K9_SUMMARY_LINES = 5

/**
 * New mail by app package, from every mail notification up now. Within one app and account, each
 * single message counts once and a summary standing alone, as K-9 posts for a single message,
 * counts as one. K-9 and Thunderbird keep only some messages up one by one, so where their
 * summary carries a number, that number and the messages its lines show are the whole count.
 */
fun mailCounts(notes: List<MailNote>): Map<String, AppMail> =
    notes.filter(::isNewMail).groupBy { it.pkg }.mapValues { (pkg, own) ->
        val counted = own.groupBy { accountKey(it.account) }.mapValues { (_, group) -> countGroup(MailApp.of(pkg), group) }
        AppMail(counted.filterKeys { it != null }.mapKeys { it.key!! }.filterValues { it > 0 }, counted[null] ?: 0)
    }

private fun countGroup(app: MailApp, group: List<MailNote>): Int {
    val (summaries, singles) = group.partition { it.summary }
    if (app == MailApp.K9 || app == MailApp.Thunderbird) {
        val past = summaries.maxOfOrNull { it.number } ?: 0
        if (past > 0) return K9_SUMMARY_LINES + past
    }
    return if (singles.isEmpty()) summaries.size else singles.size
}

/**
 * The accounts the mail notifications name, as (package, name as the app gives it), each once:
 * what the page finds by itself, without being told. Only the known mail apps are asked, as
 * those are the ones whose line above the title is the account; another app may put a folder or
 * a sender there, which must never be kept.
 */
fun namedAccounts(notes: List<MailNote>): List<Pair<String, String>> =
    notes.filter { isNewMail(it) && MailApp.of(it.pkg) != MailApp.Other }
        .mapNotNull { note -> note.account?.trim()?.takeIf { it.isNotEmpty() }?.let { note.pkg to it } }
        .distinctBy { (pkg, name) -> pkg to accountKey(name) }

/** An account row's count: how many are new since the app's notifications were last cleared. */
fun newSinceClearedLine(count: Int): String = if (count <= 0) "nothing new since cleared" else "${countWord(count)} new since cleared"

/** Home's small line under "email": how many are new, or nothing when none are. */
fun newMailLine(count: Int): String? = when {
    count <= 0 -> null
    count == 1 -> "one new email"
    else -> "${countWord(count)} new emails"
}
