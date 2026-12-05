package io.github.xerootg.zunelauncher.automation.webhooks

import io.github.xerootg.zunelauncher.automation.AutomationAction
import io.github.xerootg.zunelauncher.automation.Risk
import kotlinx.serialization.Serializable
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * A web hook the owner defined: a request sent as it is written whenever it is fired. Its
 * [address], [headers] (one "name: value" per line) and [body] can carry a secret, a token in
 * the path or an authorisation header, so the whole definition is only ever kept sealed (see
 * [WebHookStore]) and it prints nothing of itself.
 */
@Serializable
data class WebHook(
    val id: String,
    val name: String,
    val address: String,
    val method: String = GET,
    val body: String = "",
    val headers: String = "",
    val guarded: Boolean = false,
) {
    val action: AutomationAction
        get() = AutomationAction(
            webHookActionId(id),
            name,
            "web hook",
            if (guarded) Risk.Guarded else Risk.Plain,
            "send",
        )

    override fun toString() = "WebHook($id)"

    companion object {
        const val GET = "GET"
        const val POST = "POST"
    }
}

/** The provider part of every web hook action id. */
const val HOOK_PROVIDER = "hook"

fun webHookActionId(id: String) = "$HOOK_PROVIDER:$id"

/** What the web hook form says about what was typed before anything is sent. */
object WebHookForm {
    const val BAD_ADDRESS = "that is not a web address: it must start with http:// or https://"
    const val NO_NAME = "type a name for the web hook"
    const val NO_ADDRESS = "type the address to send to"

    /** The line for a header line that cannot be sent, by its place in the box, counting from one. */
    fun badHeader(line: Int) = "header line $line is not \"name: value\""
}

/**
 * [typed] as an address a web hook can be sent to, or null: only http and https, with a host,
 * and kept whole (path, query and all, since a hook's address often carries its key there).
 * https is assumed when no scheme is typed.
 */
fun hookAddress(typed: String): HttpUrl? {
    val text = typed.trim()
    if (text.isEmpty() || text.any { it.isWhitespace() }) return null
    // Only a scheme at the start counts: a query may carry another address.
    val withScheme = if (LEADING_SCHEME.containsMatchIn(text)) text else "https://$text"
    return withScheme.toHttpUrlOrNull()?.takeIf { it.host.isNotEmpty() }
}

private val LEADING_SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*://")

/** Whether a hook to [typed] would travel without encryption. */
fun hookIsPlain(typed: String): Boolean = hookAddress(typed)?.isHttps == false

/**
 * The address as a list shows it: the host (and a port that is not the usual one), with
 * anything after it hidden, so a key in the path or the query never shows on screen.
 */
fun shownAddress(address: String): String {
    val url = hookAddress(address) ?: return "an address that cannot be read"
    val host = if (url.port == HttpUrl.defaultPort(url.scheme)) url.host else "${url.host}:${url.port}"
    val more = url.encodedPath != "/" || url.encodedQuery != null || url.encodedFragment != null
    return if (more) "$host/…" else host
}

/** The header lines typed, as headers, or the number of the first line that cannot be sent. Blank lines are passed over. */
fun parseHeaders(text: String): Result<Headers> {
    val headers = Headers.Builder()
    text.lines().forEachIndexed { index, line ->
        if (line.isBlank()) return@forEachIndexed
        try {
            headers.add(line.trim())
        } catch (e: IllegalArgumentException) {
            return Result.failure(BadHeader(index + 1))
        }
    }
    return Result.success(headers.build())
}

/** A header line that cannot be sent; names only its place, never its text. */
class BadHeader(val line: Int) : IllegalArgumentException("bad header line $line")

/** What still keeps [name], [address] and [headers] from being saved, or null when they can be. */
fun formProblem(name: String, address: String, headers: String): String? = when {
    name.isBlank() -> WebHookForm.NO_NAME
    address.isBlank() -> WebHookForm.NO_ADDRESS
    hookAddress(address) == null -> WebHookForm.BAD_ADDRESS
    else -> parseHeaders(headers).exceptionOrNull()?.let { WebHookForm.badHeader((it as BadHeader).line) }
}

/**
 * The request [hook] sends, exactly as defined. A POST carries the body, with the content type
 * from the headers when one is given there, otherwise JSON when the body looks like JSON and
 * plain text when not. A GET sends no body.
 */
fun requestOf(hook: WebHook): Request {
    val url = requireNotNull(hookAddress(hook.address)) { "unreadable address" }
    val headers = parseHeaders(hook.headers).getOrThrow()
    val builder = Request.Builder().url(url).headers(headers)
    if (hook.method == WebHook.POST) {
        // A content type typed in the headers is the one sent; the body then carries none of its own.
        val typed = headers["Content-Type"]
        val type = if (typed != null) null else (if (looksLikeJson(hook.body)) JSON else TEXT).toMediaTypeOrNull()
        builder.post(hook.body.toRequestBody(type))
    } else {
        builder.get()
    }
    return builder.build()
}

private fun looksLikeJson(body: String) = body.trimStart().let { it.startsWith("{") || it.startsWith("[") }

private const val JSON = "application/json; charset=utf-8"
private const val TEXT = "text/plain; charset=utf-8"
