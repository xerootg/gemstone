package io.github.xerootg.zunelauncher.settings

import android.annotation.SuppressLint
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.motion.zuneMotion
import io.github.xerootg.zunelauncher.sources.ytmusic.YtMusicAccount
import io.github.xerootg.zunelauncher.sources.ytmusic.YtSignInPages
import io.github.xerootg.zunelauncher.sources.ytmusic.clearBrowserData
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.zuneUnits
import kotlinx.coroutines.launch

/** What turning on the YouTube Music catalogue means, in three plain sentences. */
private const val YtMusicHint = "youtube music in the marketplace uses the service's unofficial interface, so it can stop working " +
    "whenever the service changes. using it this way is outside the service's terms of service. " +
    "while it is on, it is also asked about each artist whose page you open, and the artist of the song on now playing."

/** What signing in means, said before the browser view opens. */
private const val SignInWarning = "this is not an official sign-in. it keeps a session for your google account on this phone, " +
    "sealed with a key that never leaves it. using it is outside the service's terms, and carries some risk of the account " +
    "being restricted. you can sign out at any time, which deletes the session from this phone."

private const val SwitchOnFirst = "switch youtube music on first."

/**
 * The YouTube Music page: what it is, on or off, and the optional sign-in under them. Switching
 * it off while signed in asks once, in one line, since it also signs out. Signed in, the page
 * names the account and offers sign out, and once after signing in asks whether to send the
 * ratings the phone holds of the catalogue's songs to the account.
 */
@Composable
internal fun YtMusicSettings(app: ZuneApp, open: (Screen) -> Unit) {
    val prefs = app.prefs
    val account = app.ytMusicAccount
    val on by prefs.ytMusic.collectAsState()
    val state by account.state.collectAsState()
    val signedIn = state as? YtMusicAccount.State.SignedIn
    var confirmOff by remember { mutableStateOf(false) }
    SettingHint(YtMusicHint)
    ChoiceGroup {
        SettingRow("on", selected = on) {
            confirmOff = false
            prefs.chooseYtMusic(true)
        }
        SettingRow("off", selected = !on) { if (signedIn != null) confirmOff = true else prefs.chooseYtMusic(false) }
    }
    if (confirmOff && on && signedIn != null) {
        SettingHint("switching it off also signs you out, deleting the session from this phone.")
        SettingRow("switch off and sign out") {
            confirmOff = false
            account.signOut()
            prefs.chooseYtMusic(false)
        }
    }
    Spacer(Modifier.height(zuneUnits(16f)))
    when (val now = state) {
        YtMusicAccount.State.Opening -> Unit
        is YtMusicAccount.State.SignedIn -> {
            SettingHint("signed in as ${now.name}. likes and dislikes go to your account, and your library and picks show in the marketplace.")
            SettingRow("sign out") { account.signOut() }
            RatingOffer(account)
        }
        is YtMusicAccount.State.SignedOut -> {
            now.line?.let { SettingHint(it) }
            SettingRow("sign in", blocked = if (on) null else SwitchOnFirst) { open(Screen.YtMusicWarning) }
        }
    }
}

/** The once-only question about the phone's ratings, and how sending them went. */
@Composable
private fun RatingOffer(account: YtMusicAccount) {
    val offer by account.offer.collectAsState()
    val sent by account.offerLine.collectAsState()
    offer?.let { waiting ->
        if (waiting.sending) return@let SettingHint("sending your ratings…")
        val count = if (waiting.count == 1) "1 rating" else "${waiting.count} ratings"
        SettingHint("this phone holds $count of youtube music songs. send them to your account?")
        SettingRow("yes, send them") { account.answer(YtMusicAccount.OfferAnswer.Yes) }
        SettingRow("no, keep them on this phone") { account.answer(YtMusicAccount.OfferAnswer.No) }
        SettingRow("not now") { account.answer(YtMusicAccount.OfferAnswer.NotNow) }
    }
    sent?.let { SettingHint(it) }
}

/** What signing in means, in a few sentences; only "continue" goes on to the browser view. */
@Composable
fun YtMusicWarningScreen(app: ZuneApp, open: (Screen) -> Unit) {
    val on by app.prefs.ytMusic.collectAsState()
    SettingPageFrame("sign in") {
        SettingHint(SignInWarning)
        Spacer(Modifier.height(zuneUnits(16f)))
        SettingRow("continue", blocked = if (on) null else SwitchOnFirst) { open(Screen.YtMusicSignIn) }
    }
}

/**
 * The browser view, on Google's own sign-in pages. The launcher never sees the password: it does
 * not inject anything into the pages, read their fields or change them. Once the sign-in lands on
 * the service's page, the session's cookies are taken, the view's data is wiped at once, and the
 * account proves and seals them; [done] then returns to settings. Leaving the page any way at all
 * wipes the view's data too, so backing out keeps nothing.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YtMusicSignInScreen(app: ZuneApp, done: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val account = app.ytMusicAccount
    val scope = rememberCoroutineScope()
    var line by remember { mutableStateOf<String?>(null) }
    // Taken: the view is gone while the account checks the session, and after a failure until tried again.
    var taken by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) { onDispose { clearBrowserData(context) } }

    fun landed(view: WebView, url: String?) {
        if (taken || url == null || !YtSignInPages.isSessionPage(url)) return
        val cookies = YtSignInPages.cookies()
        when {
            YtSignInPages.hasSession(cookies) -> {
                taken = true
                view.stopLoading()
                clearBrowserData(context)
                checking = true
                scope.launch {
                    val problem = account.signIn(cookies)
                    checking = false
                    if (problem == null) done() else line = problem
                }
            }
            // Signed in, but nothing to sign calls with: the service works differently now.
            YtSignInPages.signedInWithoutSession(cookies) -> line = YtMusicAccount.NEEDS_UPDATE
        }
    }

    ZuneScreen("sign in", contentTop = SettingsTop, contentMotion = { zuneMotion(SettingPageMoves) }) {
        SettingHint(if (checking) "signing in…" else line ?: "sign in to your google account on its own pages below.", Modifier.padding(bottom = zuneUnits(8f)))
        if (taken) {
            if (!checking) {
                SettingRow("try again") {
                    line = null
                    taken = false
                    attempt++
                }
            }
            return@ZuneScreen
        }
        key(attempt) {
            AndroidView(
                factory = { context ->
                    try {
                        clearBrowserData(context.applicationContext)
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            webViewClient = object : WebViewClient() {
                                // Web pages over https only: no app, no file, no plain address.
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                                    !YtSignInPages.mayOpen(request.url.toString())

                                override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) = landed(view, url)

                                override fun onPageFinished(view: WebView, url: String?) = landed(view, url)
                            }
                            loadUrl(YtSignInPages.START)
                        }
                    } catch (e: RuntimeException) {
                        line = "this phone's web view cannot be used right now: update or enable android system webview, then try again."
                        View(context)
                    }
                },
                onRelease = { (it as? WebView)?.destroy() },
                modifier = Modifier.fillMaxSize().navigationBarsPadding(),
            )
        }
    }
}
