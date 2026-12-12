package io.github.xerootg.gemstone.email

/**
 * The mail apps the email page knows by name, each with what it lets another app do. Every other
 * app that takes mail addresses can still be added by hand, as [MailApp.Other]: it opens, and its
 * compose screen opens with the address filled in, but nothing about its accounts is known.
 *
 * [packages] are every application id the app ships under. [opensAccount] says whether the
 * launcher can open one account's inbox in it, and [picksSender] whether its compose screen can
 * be told which account sends.
 */
enum class MailApp(val label: String, val packages: List<String>, val opensAccount: Opening, val picksSender: Boolean) {
    /**
     * Gmail offers no way in for another app to name an account, for opening or for writing. It
     * may list an account among its own app shortcuts, which then opens that inbox.
     */
    Gmail("gmail", listOf("com.google.android.gm"), Opening.ByAppShortcut, picksSender = false),

    /**
     * K-9 Mail and Thunderbird share one code base. Each account added through the app's own
     * shortcut list gives the account's id, which opens its inbox and chooses it as the sender.
     */
    K9("k-9 mail", listOf("com.fsck.k9"), Opening.ByAccountId, picksSender = true),
    Thunderbird("thunderbird", listOf("net.thunderbird.android", "net.thunderbird.android.beta"), Opening.ByAccountId, picksSender = true),

    /** Proton Mail opens on whichever account it has open and writes from it; nothing outside chooses. */
    Proton("proton mail", listOf("ch.protonmail.android"), Opening.AppOnly, picksSender = false),

    /** Any other mail app, added by hand. */
    Other("other", emptyList(), Opening.AppOnly, picksSender = false);

    /** How the launcher can open one account's inbox in the app. */
    enum class Opening {
        /** The app's own shortcut for the account, where it lists one. */
        ByAppShortcut,

        /** An account id the app handed over through its shortcut list. */
        ByAccountId,

        /** The app as a whole, on whatever account it shows. */
        AppOnly,
    }

    companion object {
        /** The known app shipping as [pkg], or [Other]. */
        fun of(pkg: String): MailApp = entries.firstOrNull { pkg in it.packages } ?: Other

        /** Every known application id, in the page's order. */
        val knownPackages: List<String> = entries.flatMap { it.packages }

        /** K-9 and Thunderbird's account-wise inbox and compose screens, which share their class names. */
        const val K9_HOME = "com.fsck.k9.activity.MessageHomeActivity"
        const val K9_COMPOSE = "com.fsck.k9.activity.MessageCompose"
        const val K9_SHORTCUT_ACTION = "shortcut"
        const val K9_HOME_ACCOUNT = "account_uuid"
        const val K9_COMPOSE_ACCOUNT = "account"

        /** Proton Mail's channel for new mail; its other channels are about sign-ins and sending. */
        const val PROTON_MAIL_CHANNEL = "v7_email_channel_id"

        /** K-9 and Thunderbird name each account's new-mail channel with this and the account's id. */
        const val K9_MAIL_CHANNEL = "messages_channel_"
    }
}

/**
 * What the launcher keeps of one notification from a mail app: never its sender, subject or text.
 * [owner] is the app and profile (`package#userSerial`), [account] the line the app puts above the
 * title naming the account (the address in Gmail and Proton Mail, the account's name in K-9 and
 * Thunderbird), [summary] whether it stands for a group, and [number] the count the app put on it.
 */
data class MailNote(
    val owner: String,
    val account: String?,
    val category: String?,
    val channel: String?,
    val summary: Boolean,
    val number: Int,
    val ongoing: Boolean,
) {
    val pkg: String get() = owner.substringBefore('#')
}

/**
 * Whether [note] tells of new mail, by the shape each app gives its new-mail notifications.
 * Anything ongoing (checking, sending) is never mail. K-9 and Thunderbird mark new mail as email
 * on each account's message channel; Proton Mail posts it on its mail channel; Gmail marks it as
 * email, or names the account with no category at all. Another app counts only what it marks as email.
 */
fun isNewMail(note: MailNote): Boolean {
    if (note.ongoing) return false
    val email = note.category == EMAIL_CATEGORY
    return when (MailApp.of(note.pkg)) {
        MailApp.K9, MailApp.Thunderbird -> email || note.channel?.startsWith(MailApp.K9_MAIL_CHANNEL) == true
        MailApp.Proton -> email || note.channel == MailApp.PROTON_MAIL_CHANNEL
        MailApp.Gmail -> email || (note.category == null && !note.account.isNullOrBlank())
        MailApp.Other -> email
    }
}

/** Android's category for a notification about mail, as `Notification.CATEGORY_EMAIL` spells it. */
const val EMAIL_CATEGORY = "email"
