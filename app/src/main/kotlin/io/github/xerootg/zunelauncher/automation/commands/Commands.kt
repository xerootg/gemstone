package io.github.xerootg.zunelauncher.automation.commands

import kotlinx.serialization.Serializable

/**
 * Something on this phone the owner set up to start from the automation page: a Tasker task, an
 * app's shortcut, or a link. Each is kept in its own sealed list (see [CommandActions]); [guarded]
 * makes it fire only from the confirmation and its hold.
 */
interface Command {
    val id: String
    val name: String
    val guarded: Boolean
}

/** A Tasker task, by the name it has in Tasker, which is also its name here. */
@Serializable
data class TaskerTask(override val id: String, val task: String, override val guarded: Boolean = false) : Command {
    override val name: String get() = task
}

/**
 * One of an app's shortcuts, by the app's key (which names its profile) and the shortcut's id,
 * with the name the owner gave it and the app's name when it was chosen, for the line under it.
 */
@Serializable
data class ShortcutCommand(
    override val id: String,
    override val name: String,
    val appKey: String,
    val appName: String,
    val shortcutId: String,
    override val guarded: Boolean = false,
) : Command

/**
 * An address opened with whichever app handles it. It can carry a secret (a token in a deep
 * link), so it is only ever kept sealed and prints nothing of itself.
 */
@Serializable
data class LinkCommand(
    override val id: String,
    override val name: String,
    val address: String,
    override val guarded: Boolean = false,
) : Command {
    override fun toString() = "LinkCommand($id)"
}

/** The provider part of each kind's action ids. */
const val TASKER_PROVIDER = "tasker"
const val SHORTCUT_PROVIDER = "shortcut"
const val LINK_PROVIDER = "link"

/** What the forms say about what was typed before anything is saved. */
object CommandForm {
    const val NO_NAME = "type a name for it"
    const val NO_TASK = "type the task's name exactly as it is in tasker"
    const val EDGE_SPACE = "it starts or ends with a space: tasker finds it only if its name does too"
    const val NO_ADDRESS = "type the address to open"
    const val BAD_ADDRESS = "that is not an address: it starts with a scheme, such as https: or an app's own"
    const val NO_CALLS = "addresses that call, text or email cannot be added here"
}

// Schemes whose app would start a call or a message; none of them is ever opened from here.
private val CALLING = setOf("tel", "sms", "smsto", "mms", "mmsto", "mailto", "callto", "sip", "sips", "voicemail", "imto")

private val LEADING_SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*:")

/** The scheme [address] starts with, lowercased, or null when it has none. */
fun schemeOf(address: String): String? = LEADING_SCHEME.find(address.trim())?.value?.dropLast(1)?.lowercase()

/** What still keeps a link from being saved, or null when it can be. */
fun linkProblem(name: String, address: String): String? {
    val text = address.trim()
    val scheme = schemeOf(text)
    return when {
        name.isBlank() -> CommandForm.NO_NAME
        text.isEmpty() -> CommandForm.NO_ADDRESS
        scheme == null || text.length == scheme.length + 1 || text.any { it.isWhitespace() } -> CommandForm.BAD_ADDRESS
        scheme in CALLING -> CommandForm.NO_CALLS
        else -> null
    }
}

/**
 * [address] as it is opened: trimmed, its scheme in lower case, since apps say which schemes they
 * open in lower case and the phone matches them exactly; the rest is left as typed.
 */
fun openedAddress(address: String): String {
    val text = address.trim()
    val scheme = schemeOf(text) ?: return text
    return scheme + text.substring(scheme.length)
}

/**
 * A link as a list shows it: its scheme and host, with everything after them hidden (a user and
 * password before the host too), so a token in the path, the query or the fragment never shows
 * on screen. An address with no host shows only its scheme.
 */
fun shownLink(address: String): String {
    val text = address.trim()
    val scheme = schemeOf(text) ?: return "an address that cannot be read"
    val rest = text.substring(scheme.length + 1)
    if (!rest.startsWith("//")) return if (rest.isEmpty()) "$scheme:" else "$scheme:…"
    val authority = rest.drop(2).takeWhile { it != '/' && it != '?' && it != '#' }
    val host = authority.substringAfterLast('@')
    val more = rest.length > 2 + authority.length || host.length < authority.length
    return "$scheme://$host" + if (more) "/…" else ""
}

/** A shortcut picked to add, carried to its form: the app's key and name, the shortcut's id and label. */
data class PickedShortcut(val appKey: String, val appName: String, val shortcutId: String, val label: String)
