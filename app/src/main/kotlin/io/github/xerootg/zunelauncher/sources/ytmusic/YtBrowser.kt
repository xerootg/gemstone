package io.github.xerootg.zunelauncher.sources.ytmusic

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewDatabase
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * What the sign-in's browser view needs from this package. The view shows only the service's and
 * Google's own pages, unaltered: nothing is injected into them and none of their fields is read.
 * All the launcher ever takes from it is the cookies left for the service's page once the
 * sign-in has landed there.
 */
object YtSignInPages {
    /** Where the browser view starts. */
    const val START = YtMusicInterface.SIGN_IN

    /** Whether the browser view may go to [url]: web pages over https only, never an app or a plain address. */
    fun mayOpen(url: String): Boolean = url.toHttpUrlOrNull()?.isHttps == true

    /** Whether [url] is the service's own page, where a finished sign-in lands. */
    fun isSessionPage(url: String): Boolean = url.toHttpUrlOrNull()?.let(YtMusicInterface::signable) == true

    /** The browser view's cookies for the service's page; call on the main thread. */
    fun cookies(): String? = CookieManager.getInstance().getCookie(YtMusicInterface.SESSION_PAGE)

    /** Whether [cookies] show that the sign-in finished but hold no cookie a call can be signed with. */
    fun signedInWithoutSession(cookies: String?): Boolean =
        YtSession.showsSignIn(cookies) && YtSession.cookiesOf(cookies)[YtMusicInterface.SIGNING_COOKIE] == null

    /** Whether [cookies] hold what signing in needs. */
    fun hasSession(cookies: String?): Boolean = YtSession.cookiesOf(cookies)[YtMusicInterface.SIGNING_COOKIE] != null
}

/**
 * Wipes everything a browser view keeps on the phone (cookies, site storage, cache, saved
 * sign-ins), so no copy of a session outlives the moment it was sealed or signed out of. The
 * launcher shows no other web pages, so nothing else is lost. Call on the main thread. A phone
 * whose web view is missing or being updated has nothing of it to clear.
 */
fun clearBrowserData(context: Context) {
    try {
        CookieManager.getInstance().apply {
            removeAllCookies(null)
            flush()
        }
        WebStorage.getInstance().deleteAllData()
        WebViewDatabase.getInstance(context).clearHttpAuthUsernamePassword()
        // The cache is cleared through a view, the only way the platform offers.
        WebView(context).apply {
            clearCache(true)
            clearHistory()
            destroy()
        }
    } catch (e: RuntimeException) {
        // No web view to clear.
    }
}
