package io.github.xerootg.zunelauncher.sources.ytmusic

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewDatabase
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import io.github.xerootg.zunelauncher.data.StoredFiles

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

    /** What a page the browser view arrived at means for the sign-in. */
    enum class Landing {
        /** Not there yet: a sign-in page, or the service's page before anyone signed in. */
        NotYet,

        /** On the service's page with a session to take. */
        Session,

        /** Signed in, but with nothing a call can be signed with: the service works differently now. */
        NeedsUpdate,
    }

    /** What arriving at [url] means, with [cookies] the browser view holds for the service's page (read only there). */
    fun landing(url: String?, cookies: () -> String?): Landing {
        if (url?.toHttpUrlOrNull()?.let(YtMusicInterface::signable) != true) return Landing.NotYet
        val found = cookies()
        return when {
            YtSession.cookiesOf(found)[YtMusicInterface.SIGNING_COOKIE] != null -> Landing.Session
            YtSession.showsSignIn(found) -> Landing.NeedsUpdate
            else -> Landing.NotYet
        }
    }

    /** The browser view's cookies for the service's page; call on the main thread. */
    fun cookies(): String? = CookieManager.getInstance().getCookie(YtMusicInterface.SESSION_PAGE)
}

// Set before the browser view is first made and dropped only once its data is wiped, so data a
// sign-in left behind when the app stopped in the middle (killed, crashed, updated) is wiped at
// the next start. Beside the sealed sign-ins, which the backup rules leave out.
private const val MARKS = StoredFiles.SIGN_INS
internal const val MAY_HOLD_DATA = "ytmusic:browser-data"

private fun marks(context: Context) = context.getSharedPreferences(MARKS, Context.MODE_PRIVATE)

/** Notes that the browser view is about to hold data, before it is made; written at once. */
fun browserMayHoldData(context: Context) {
    marks(context).edit().putBoolean(MAY_HOLD_DATA, true).commit()
}

/** At start: wipes what a browser view left behind when the app last stopped before wiping it. Main thread. */
fun clearBrowserDataLeftBehind(context: Context) {
    if (marks(context).getBoolean(MAY_HOLD_DATA, false)) clearBrowserData(context)
}

/**
 * Wipes everything a browser view keeps on the phone (cookies, site storage, cache, saved
 * sign-ins), so no copy of a session outlives the moment it was sealed or signed out of. The
 * launcher shows no other web pages, so nothing else is lost. Call on the main thread. Cookies
 * go only when the platform says so, later: [then] runs once they have, so a browser view about
 * to load waits for it rather than finding old cookies or losing new ones to the wipe. While
 * [viewAlive], a browser view still exists and may write again until it is destroyed, so the mark
 * stays for the wipe made once it is gone. False when the phone's web view is missing or being
 * updated, which leaves nothing to clear now and [then] never run.
 */
fun clearBrowserData(context: Context, viewAlive: Boolean = false, then: () -> Unit = {}): Boolean = try {
    WebStorage.getInstance().deleteAllData()
    WebViewDatabase.getInstance(context).clearHttpAuthUsernamePassword()
    // The cache is cleared through a view, the only way the platform offers.
    WebView(context).apply {
        clearCache(true)
        clearHistory()
        destroy()
    }
    val cookies = CookieManager.getInstance()
    cookies.removeAllCookies {
        cookies.flush()
        if (!viewAlive) marks(context).edit().remove(MAY_HOLD_DATA).apply()
        then()
    }
    true
} catch (e: RuntimeException) {
    // One being updated may still hold data, so the mark stays for the next start.
    false
}
