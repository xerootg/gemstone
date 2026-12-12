package io.github.xerootg.gemstone.email

import io.github.xerootg.gemstone.messaging.countWord

/**
 * New mail in one app, counted from the notifications it has up: by account ([byAccount], keyed
 * by the account's identity in the app, see [noteRef]), by the name the app shows where it gives
 * nothing more ([byName], keyed by [accountKey]) and, for mail that names no account, [unnamed].
 * [names] is the name each identity's notifications show, for an account on the page that is not
 * yet tied to its identity. It is what the app is notifying about, so it means "new since the
 * notifications were last cleared", not the inbox's unread count.
 */
data class AppMail(
    val byAccount: Map<String, Int>,
    val unnamed: Int,
    val byName: Map<String, Int> = emptyMap(),
    val names: Map<String, String> = emptyMap(),
) {
    val total: Int get() = byAccount.values.sum() + byName.values.sum() + unnamed
}

/**
 * The identity in its app of the account [note] is about, by what the app gives: the account id
 * a K-9 or Thunderbird new-mail channel is named after, or the address Gmail and Proton Mail put
 * above the title. Null when the app gives neither, and the note can only be told by its name.
 */
fun noteRef(note: MailNote): String? = when (MailApp.of(note.pkg).identifiedBy) {
    MailApp.Identity.AccountId -> MailApp.k9ChannelAccount(note.channel)
    MailApp.Identity.Address -> accountKey(note.account)
    MailApp.Identity.Name -> null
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
        val app = MailApp.of(pkg)
        val byRef = own.groupBy(::noteRef)
        val referred = byRef.filterKeys { it != null }.mapKeys { it.key!! }
        val byName = byRef[null].orEmpty().groupBy { accountKey(it.account) }
        AppMail(
            byAccount = referred.mapValues { countGroup(app, it.value) }.filterValues { it > 0 },
            unnamed = byName[null]?.let { countGroup(app, it) } ?: 0,
            byName = byName.filterKeys { it != null }.mapKeys { it.key!! }.mapValues { countGroup(app, it.value) }.filterValues { it > 0 },
            names = referred.mapNotNull { (ref, group) -> group.firstNotNullOfOrNull { accountKey(it.account) }?.let { ref to it } }.toMap(),
        )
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
 * An account found without the owner's telling: in app [pkg], shown by the app as [name], with
 * its identity in the app, [ref], where the app gives one (see [noteRef]).
 */
data class FoundAccount(val pkg: String, val name: String, val ref: String? = null)

/**
 * The accounts the mail notifications name, each once by identity, or by name where the app
 * gives none: what the page finds by itself, without being told. Only the known mail apps are
 * asked, as those are the ones whose line above the title is the account; another app may put a
 * folder or a sender there, which must never be kept.
 */
fun namedAccounts(notes: List<MailNote>): List<FoundAccount> =
    notes.filter { isNewMail(it) && MailApp.of(it.pkg) != MailApp.Other }
        .mapNotNull { note -> note.account?.trim()?.takeIf { it.isNotEmpty() }?.let { FoundAccount(note.pkg, it, noteRef(note)) } }
        .distinctBy { found -> found.pkg to (found.ref ?: accountKey(found.name)) }

/** An account row's count: how many are new since the app's notifications were last cleared. */
fun newSinceClearedLine(count: Int): String = if (count <= 0) "nothing new since cleared" else "${countWord(count)} new since cleared"

/** Home's small line under "email": how many are new, or nothing when none are. */
fun newMailLine(count: Int): String? = when {
    count <= 0 -> null
    count == 1 -> "one new email"
    else -> "${countWord(count)} new emails"
}
