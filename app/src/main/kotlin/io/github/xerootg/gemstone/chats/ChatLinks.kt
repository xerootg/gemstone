package io.github.xerootg.gemstone.chats

import java.net.URI

/**
 * A messaging app whose conversation links the owner can pin: its [id], as kept and as shown
 * ("ana · discord"), and the [packages] it is installed as, the everyday one first.
 */
enum class ChatApp(val id: String, val packages: List<String>) {
    Discord("discord", listOf("com.discord")),
    Signal("signal", listOf("org.thoughtcrime.securesms")),
    Telegram("telegram", listOf("org.telegram.messenger", "org.telegram.messenger.web")),
    WhatsApp("whatsapp", listOf("com.whatsapp", "com.whatsapp.w4b"));

    companion object {
        fun byId(id: String): ChatApp? = entries.firstOrNull { it.id == id }

        /** The app installed as [pkg], or null when it is none of these. */
        fun byPackage(pkg: String): ChatApp? = entries.firstOrNull { pkg in it.packages }
    }
}

/**
 * A conversation link as it is kept and opened: its [app], what kind of conversation it names
 * ([kind], such as "direct message"), and [address], always the app's own web form, whatever form
 * was pasted, so every link of one app opens one way.
 */
data class ChatTarget(val app: ChatApp, val kind: String, val address: String) {
    override fun toString() = "ChatTarget(${app.id}, $kind)"
}

/** What the form says about a link before anything is saved. */
object ChatLinkForm {
    const val NO_NAME = "type a name for it"
    const val NO_LINK = "paste the conversation's link"
    const val NOT_A_LINK = "that is not a conversation link from discord, signal, telegram or whatsapp"
    const val DISCORD = "a discord link names one channel: discord.com/channels/@me/… for a direct message, or discord.com/channels/<server>/<channel>"
    const val SIGNAL = "a signal link is signal.me/#p/ and a number starting with +, or signal.me/#eu/ and a username link"
    const val TELEGRAM = "a telegram link is t.me/ and a username, or tg://resolve?domain= and a username"
    const val WHATSAPP = "a whatsapp link is wa.me/ and a number with its country code, digits only"
}

/** A pasted link read as far as it goes: the [target] it names, or why it names none ([problem]). */
data class ReadLink(val target: ChatTarget?, val problem: String?) {
    override fun toString() = "ReadLink(${target?.app?.id}, $problem)"
}

private val Digits = Regex("[0-9]{1,25}")
private val Number = Regex("\\+[0-9]{7,15}")
private val Base64Url = Regex("[A-Za-z0-9_-]{8,}")

// Telegram's own rule for usernames: a letter first, then letters, digits and underscores.
private val TelegramName = Regex("[A-Za-z][A-Za-z0-9_]{3,31}")
private val WhatsAppNumber = Regex("[0-9]{7,15}")

private val DiscordHosts = setOf("discord.com", "discordapp.com").flatMap { listOf(it, "www.$it", "canary.$it", "ptb.$it") }.toSet()
private val Hosts = DiscordHosts + setOf("signal.me", "t.me", "telegram.me", "www.t.me", "wa.me", "www.wa.me")

/**
 * Reads [text] as a conversation link of one of the apps in [ChatApp]. A link pasted without its
 * https:// is taken with it, as some apps copy it that way. Anything else in the link (a message
 * to fill in, say) makes it not one: only the conversation is ever opened.
 */
fun readChatLink(text: String): ReadLink {
    val typed = text.trim()
    if (typed.isEmpty()) return ReadLink(null, ChatLinkForm.NO_LINK)
    if (typed.any { it.isWhitespace() }) return ReadLink(null, ChatLinkForm.NOT_A_LINK)
    val withScheme = if (!typed.contains("://") && Hosts.any { typed.lowercase().startsWith("$it/") }) "https://$typed" else typed
    val uri = runCatching { URI(withScheme) }.getOrNull() ?: return ReadLink(null, ChatLinkForm.NOT_A_LINK)
    val scheme = uri.scheme?.lowercase()
    val host = uri.host?.lowercase()
    return when {
        scheme == "discord" -> discord(uri.rawPath, uri.rawQuery, uri.rawFragment)
        scheme == "tg" -> telegramScheme(uri)
        scheme != "https" && scheme != "http" -> ReadLink(null, ChatLinkForm.NOT_A_LINK)
        host in DiscordHosts -> discord(uri.rawPath, uri.rawQuery, uri.rawFragment)
        host == "signal.me" -> signal(uri)
        host == "t.me" || host == "www.t.me" || host == "telegram.me" -> telegram(uri)
        host == "wa.me" || host == "www.wa.me" -> whatsApp(uri)
        else -> ReadLink(null, ChatLinkForm.NOT_A_LINK)
    }
}

// Where a link can begin: a scheme these apps use, or one of their hosts written without one.
private val LinkStarts = listOf("https://", "http://", "discord:", "tg:") + Hosts.map { "$it/" }

// What ends a link in running text: a space, or a mark no conversation link holds.
private fun endsLink(c: Char) = c.isWhitespace() || c in "<>\"'`()[]{}“”‘’«»"

// Sentence marks that follow a link in text rather than belong to it.
private const val TrailingMarks = ".,!?;:)]}\"'”’»"

/**
 * The first conversation link in [text], as shared from another app with words around it, or
 * null. A link starts at a scheme or at one of the apps' hosts, whatever is joined on before it
 * ("chat:https://…"), but not partway through a longer name; it runs to a space or a bracket or
 * quote, and the sentence marks after it are left off. One with more than marks after such a
 * bracket or quote, before the next space, is not taken, as cutting it there could change who it names.
 */
fun findChatLink(text: String): String? {
    for (i in text.indices) {
        // A host or scheme inside a longer word (notwa.me/…) starts nothing.
        val before = text.getOrNull(i - 1)
        if (before != null && (before.isLetterOrDigit() || before in ".-_@")) continue
        // Matched in place, as lowercasing some letters changes the text's length.
        if (LinkStarts.none { text.regionMatches(i, it, 0, it.length, ignoreCase = true) }) continue
        var end = i
        while (end < text.length && !endsLink(text[end])) end++
        val candidate = text.substring(i, end).trimEnd { it in TrailingMarks }
        // Only marks may follow it before the next space: a link cut short by a bracket or quote
        // inside it ("wa.me/1555123)4567") could name someone else, so it is not taken.
        var after = i + candidate.length
        while (after < text.length && !text[after].isWhitespace()) {
            if (text[after] !in TrailingMarks && !endsLink(text[after])) break
            after++
        }
        val cutShort = after < text.length && !text[after].isWhitespace()
        if (!cutShort && readChatLink(candidate).target != null) return candidate
    }
    return null
}

/** What still keeps a conversation link from being saved, or null when it can be. */
fun chatLinkProblem(name: String, link: String): String? = if (name.isBlank()) ChatLinkForm.NO_NAME else readChatLink(link).problem

// discord.com/channels/@me/<channel> or /channels/<server>/<channel>, with a message's id after
// it where one was copied; the discord:// form carries the same path under any host.
private fun discord(path: String?, query: String?, fragment: String?): ReadLink {
    val bad = ReadLink(null, ChatLinkForm.DISCORD)
    if (query != null || fragment != null) return bad
    val parts = path.orEmpty().trim('/').split('/')
    if (parts.size !in 3..4 || parts[0] != "channels") return bad
    val place = parts[1]
    if (place != "@me" && !Digits.matches(place)) return bad
    if (!parts.drop(2).all { Digits.matches(it) }) return bad
    val kind = if (place == "@me") "direct message" else "server channel"
    return ReadLink(ChatTarget(ChatApp.Discord, kind, "https://discord.com/" + parts.joinToString("/")), null)
}

// signal.me/#p/+<number>, or signal.me/#eu/<username link>: the conversation is in the fragment.
private fun signal(uri: URI): ReadLink {
    val bad = ReadLink(null, ChatLinkForm.SIGNAL)
    if (uri.rawQuery != null || uri.rawPath.orEmpty().trim('/').isNotEmpty()) return bad
    val fragment = uri.rawFragment ?: return bad
    return when {
        fragment.startsWith("p/") && Number.matches(fragment.removePrefix("p/")) ->
            ReadLink(ChatTarget(ChatApp.Signal, "chat by number", "https://signal.me/#$fragment"), null)
        fragment.startsWith("eu/") && Base64Url.matches(fragment.removePrefix("eu/")) ->
            ReadLink(ChatTarget(ChatApp.Signal, "chat by username", "https://signal.me/#$fragment"), null)
        else -> bad
    }
}

private fun telegram(uri: URI): ReadLink {
    val name = uri.rawPath.orEmpty().trim('/')
    if (uri.rawQuery != null || uri.rawFragment != null || !TelegramName.matches(name)) return ReadLink(null, ChatLinkForm.TELEGRAM)
    return telegramTarget(name)
}

// tg://resolve?domain=<username>, the only parameter taken.
private fun telegramScheme(uri: URI): ReadLink {
    val bad = ReadLink(null, ChatLinkForm.TELEGRAM)
    // A hierarchical tg:resolve?… keeps "resolve" as its host; an opaque one as its whole part.
    val rest = uri.rawSchemeSpecificPart.orEmpty().removePrefix("//")
    if (uri.rawFragment != null || !rest.startsWith("resolve?")) return bad
    val params = rest.removePrefix("resolve?").split('&')
    val name = params.singleOrNull()?.takeIf { it.startsWith("domain=") }?.removePrefix("domain=") ?: return bad
    return if (TelegramName.matches(name)) telegramTarget(name) else bad
}

private fun telegramTarget(name: String) = ReadLink(ChatTarget(ChatApp.Telegram, "chat by username", "https://t.me/$name"), null)

private fun whatsApp(uri: URI): ReadLink {
    val number = uri.rawPath.orEmpty().trim('/')
    if (uri.rawQuery != null || uri.rawFragment != null || !WhatsAppNumber.matches(number)) return ReadLink(null, ChatLinkForm.WHATSAPP)
    return ReadLink(ChatTarget(ChatApp.WhatsApp, "chat by number", "https://wa.me/$number"), null)
}

/**
 * The addresses to hand the app for [target], in the order to try them: the web form, which the
 * app takes as its own, then the app's own scheme where it has one, for an app that takes only
 * that. The last way, the web form to any app, is the opener's; see [chatLinkIntents].
 */
fun appAddresses(target: ChatTarget): List<String> = when (target.app) {
    ChatApp.Discord -> listOf(target.address, "discord://-/" + target.address.removePrefix("https://discord.com/"))
    ChatApp.Telegram -> listOf(target.address, "tg://resolve?domain=" + target.address.removePrefix("https://t.me/"))
    ChatApp.Signal, ChatApp.WhatsApp -> listOf(target.address)
}
