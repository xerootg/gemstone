package io.github.xerootg.zunelauncher.sources

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** What the sign-in forms say about an address before any server is asked. */
object ServerAddress {
    const val BAD_ADDRESS = "that is not a web address"
    const val NO_HTTPS = "cannot reach the server over https: if it only speaks plain http, type http:// before the address"

    /**
     * A server's address as typed, made whole: https when no scheme is given, and without a name
     * and password in the address itself (those go in the form's own boxes), a query, a fragment
     * or a trailing slash. [trim] takes off the path segments a server's own pages or API add,
     * which an owner may have copied along, so the calls can add their own path. Null when it is
     * not a web address at all.
     */
    fun of(typed: String, trim: (List<String>) -> List<String> = { it }): HttpUrl? {
        val text = typed.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        val withScheme = if ("://" in text) text else "https://$text"
        val url = withScheme.toHttpUrlOrNull() ?: return null
        val segments = trim(url.pathSegments.filter { it.isNotEmpty() })
        return url.newBuilder().username("").password("").query(null).fragment(null).encodedPath("/").apply { segments.forEach(::addPathSegment) }.build()
    }

    /** Whether what was typed would travel without encryption: plain http. */
    fun isPlain(typed: String): Boolean = of(typed)?.isHttps == false

    /** Whether a failure to reach [typed] may only be the guessed https: no scheme was typed. */
    fun guessedHttps(typed: String): Boolean = "://" !in typed
}
