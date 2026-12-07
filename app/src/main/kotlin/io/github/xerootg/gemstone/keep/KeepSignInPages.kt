package io.github.xerootg.gemstone.keep

import android.webkit.CookieManager
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * What the Google Keep sign-in's browser view needs. The view shows Google's own sign-in page for
 * adding an account to a phone, unaltered: nothing is injected into it and none of its fields is
 * read, so the password never passes through the launcher. Once the owner has signed in and
 * agreed, the page leaves a one-time token in a cookie, and that cookie is all the launcher takes.
 */
object KeepSignInPages {
    /** Where the browser view starts. */
    const val START = "https://accounts.google.com/EmbeddedSetup"

    /** The page whose cookies hold the token. */
    private const val COOKIE_PAGE = "https://accounts.google.com"
    private const val TOKEN_COOKIE = "oauth_token"

    /** Whether the browser view may go to [url]: web pages over https only, never an app or a plain address. */
    fun mayOpen(url: String): Boolean = url.toHttpUrlOrNull()?.isHttps == true

    /** The one-time token in a browser's Cookie header ("a=1; b=2"), or null while there is none. */
    fun tokenOf(header: String?): String? = header.orEmpty().split(';').firstNotNullOfOrNull { part ->
        val value = part.substringAfter('=', "").trim()
        // Only visible ASCII can go in a form field as sent.
        value.takeIf { part.substringBefore('=').trim() == TOKEN_COOKIE && it.isNotEmpty() && it.all { c -> c in '!'..'~' } }
    }

    /** The token the browser view holds for Google's sign-in page, if the sign-in has got that far; main thread. */
    fun token(): String? = tokenOf(CookieManager.getInstance().getCookie(COOKIE_PAGE))
}
