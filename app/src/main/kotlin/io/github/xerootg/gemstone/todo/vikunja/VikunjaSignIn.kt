package io.github.xerootg.gemstone.todo.vikunja

import io.github.xerootg.gemstone.sources.ServerAddress
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.security.SecureRandom

/**
 * The OpenID Connect sign-in, done the way Vikunja's own web pages do it, as pure functions of
 * addresses. The browser view goes to the provider's page with the web pages' own registered
 * return address and a random state; the provider sends the browser back there with a one-time
 * code, which is caught before it loads, checked against the state and traded with the server.
 * The password is typed into the provider's page only and never passes through the launcher.
 */
object VikunjaSignIn {
    /** The server's address as typed, made whole, with the API's path or the sign-in page's taken off if copied along. */
    fun server(typed: String): HttpUrl? = ServerAddress.of(typed) { segments ->
        val api = segments.indexOf("api")
        if (api >= 0) segments.take(api) else segments.dropLastWhile { it == "login" }
    }

    /**
     * Where the server's web pages live: the address it gives for them, or the server itself when
     * it gives none (the pages and the API are usually served together). Always ends in a slash.
     */
    fun frontend(info: VikunjaInfo, server: HttpUrl): HttpUrl {
        val given = info.frontendUrl.trim().toHttpUrlOrNull()?.takeIf { it.scheme == "http" || it.scheme == "https" }
        val base = (given ?: server).newBuilder().query(null).fragment(null).build()
        return if (base.encodedPath.endsWith("/")) base else base.newBuilder().addPathSegment("").build()
    }

    /** The return address the server's web pages register for [provider]: their own, under auth/openid. */
    fun redirectUri(frontend: HttpUrl, provider: OidcProvider): String =
        frontend.newBuilder().addPathSegment("auth").addPathSegment("openid").addPathSegment(provider.key).build().toString()

    /** A fresh random state, 24 letters and digits, as the web pages make one. */
    fun newState(random: SecureRandom = SecureRandom()): String = String(CharArray(24) { StateLetters[random.nextInt(StateLetters.length)] })

    /** The provider's page to open, asking for a code to come back to [redirect] with [state]; null when its address is not a web address. */
    fun authorizeUrl(provider: OidcProvider, redirect: String, state: String): String? =
        provider.authUrl.toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("client_id", provider.clientId)
            ?.addQueryParameter("redirect_uri", redirect)
            ?.addQueryParameter("response_type", "code")
            ?.addQueryParameter("scope", provider.scope.ifBlank { OidcProvider.DEFAULT_SCOPE })
            ?.addQueryParameter("state", state)
            ?.build()?.toString()

    /** What a navigation in the browser view is, against the return address. */
    sealed interface Landing {
        /** Somewhere else: the provider's own pages, left to load. */
        data object NotYet : Landing

        /** Back at the return address with a code and the right state. */
        data class Code(val code: String) : Landing

        /** Back with a state that is not this sign-in's: the code is not used. */
        data object WrongState : Landing

        /** Back with an error from the provider, or with no code at all. */
        data class Refused(val error: String) : Landing
    }

    /**
     * Whether [url] is the return address [redirect] (same scheme, host, port and path; its query
     * aside), and if so what it brings back for the sign-in that sent [state].
     */
    fun landing(url: String, redirect: String, state: String): Landing {
        val at = url.toHttpUrlOrNull() ?: return Landing.NotYet
        val back = redirect.toHttpUrlOrNull() ?: return Landing.NotYet
        if (at.scheme != back.scheme || at.host != back.host || at.port != back.port || at.encodedPath.trimEnd('/') != back.encodedPath.trimEnd('/')) {
            return Landing.NotYet
        }
        if (at.queryParameter("state") != state) return Landing.WrongState
        at.queryParameter("error")?.let { return Landing.Refused(it) }
        val code = at.queryParameter("code")
        return if (code.isNullOrEmpty()) Landing.Refused("no code") else Landing.Code(code)
    }

    /** Whether the browser view may go to [url]: web pages only, never an app, a file or anything else. */
    fun mayOpen(url: String): Boolean = url.toHttpUrlOrNull() != null

    private const val StateLetters = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
}
