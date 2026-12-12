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
 * New mail by app package, from every mail notification up now. Within one app and account, each
 * single message counts once. A group's summary adds the number the app put on it, which K-9 and
 * Thunderbird use for the messages they no longer show one by one; a summary standing alone, as
 * K-9 posts for a single message, counts as one message.
 */
fun mailCounts(notes: List<MailNote>): Map<String, AppMail> =
    notes.filter(::isNewMail).groupBy { it.pkg }.mapValues { (pkg, own) ->
        val counted = own.groupBy { accountKey(it.account) }.mapValues { (_, group) -> countGroup(MailApp.of(pkg), group) }
        AppMail(counted.filterKeys { it != null }.mapKeys { it.key!! }.filterValues { it > 0 }, counted[null] ?: 0)
    }

private fun countGroup(app: MailApp, group: List<MailNote>): Int {
    val (summaries, singles) = group.partition { it.summary }
    val extra = if (app == MailApp.K9 || app == MailApp.Thunderbird) summaries.sumOf { it.number.coerceAtLeast(0) } else 0
    val total = singles.size + extra
    return if (total == 0) summaries.size else total
}

/**
 * The accounts the mail notifications name, as (package, name as the app gives it), each once:
 * what the page finds by itself, without being told.
 */
fun namedAccounts(notes: List<MailNote>): List<Pair<String, String>> =
    notes.filter(::isNewMail)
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
