package io.github.xerootg.gemstone.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.motion.gemItem
import io.github.xerootg.gemstone.nextcloud.Nextcloud
import io.github.xerootg.gemstone.nextcloud.NextcloudAccount
import io.github.xerootg.gemstone.sources.ServerAddress
import io.github.xerootg.gemstone.ui.EntryKind
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.GemTextBox
import io.github.xerootg.gemstone.ui.GemWideButton
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.listFoot
import io.github.xerootg.gemstone.ui.scrollBar
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** How the Nextcloud account stands, in one line. */
internal fun nextcloudLine(state: NextcloudAccount.State): String = when (state) {
    is NextcloudAccount.State.SignedIn -> "signed in as ${state.displayName.ifBlank { state.loginName }}"
    is NextcloudAccount.State.SignedOut -> state.line ?: "not signed in"
}

/**
 * Nextcloud's page. Signed out: the server's address, and signing in on the server's own page in
 * the owner's browser, which may go through whatever sign-in the server uses; the page waits
 * there until access is granted. Signed in: who, at which server and version, and sign out. The
 * address typed is kept through the page being rebuilt.
 */
@Composable
fun NextcloudAccountScreen(app: GemApp) {
    val nextcloud = app.nextcloud
    val state by nextcloud.account.state.collectAsState()
    GemScreen("nextcloud", contentTop = SettingsTop) {
        val list = rememberLazyListState()
        LazyColumn(
            Modifier.fillMaxSize().imePadding().scrollBar(list),
            list,
            contentPadding = PaddingValues(top = gemUnits(SettingsLead), bottom = listFoot() + gemUnits(SettingsTail)),
        ) {
            when (val now = state) {
                // One item each, laid out as a column: the page is short, and its parts change together.
                is NextcloudAccount.State.SignedIn -> item(key = "signed in") { Column { SignedIn(nextcloud, now) } }
                is NextcloudAccount.State.SignedOut -> item(key = "signed out") { Column { SignedOut(nextcloud, now) } }
            }
        }
    }
}

@Composable
private fun SignedIn(nextcloud: Nextcloud, state: NextcloudAccount.State.SignedIn) {
    val scope = rememberCoroutineScope()
    val trouble by nextcloud.trouble.collectAsState()
    // Read each time the page opens, so a name or version changed at the server shows.
    LaunchedEffect(Unit) { nextcloud.refresh() }
    val host = state.server.toHttpUrlOrNull()?.host ?: state.server
    val who = if (state.displayName.isBlank() || state.displayName == state.loginName) state.loginName else "${state.displayName} (${state.loginName})"
    var slot = 0
    FormNote("signed in as $who at $host.", Modifier.gemItem(slot++))
    FormNote(if (state.version.isBlank()) "reading the server's version…" else "nextcloud ${state.version}", Modifier.gemItem(slot++))
    trouble?.let { FormNote(it, Modifier.gemItem(slot++).announced()) }
    Spacer(Modifier.height(gemUnits(16f)))
    SettingRow("sign out", Modifier.gemItem(slot), detail = "deletes this phone's app password at the server and here") {
        // Started even if the page goes in the same instant; signing out turns this page into the signed-out form.
        scope.launch(start = CoroutineStart.ATOMIC) { nextcloud.signOut() }
    }
}

@Composable
private fun SignedOut(nextcloud: Nextcloud, state: NextcloudAccount.State.SignedOut) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val signIn by nextcloud.signIn.collectAsState()
    val trouble by nextcloud.trouble.collectAsState()
    var address by rememberSaveable { mutableStateOf(state.server.orEmpty()) }
    var said by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val noBrowser = "no app on this phone opens web pages, so the server's sign-in page cannot be shown"
    val waiting = signIn as? Nextcloud.SignIn.Waiting
    var slot = 0
    // What a sign-out the server did not hear left, or why the account was signed out; not while
    // a new sign-in is waiting, as that is already the answer to it.
    (trouble ?: state.line)?.takeIf { waiting == null }?.let { FormNote(it, Modifier.gemItem(slot++).announced()) }
    FormNote(
        "type the address of your nextcloud server, then sign in on its own page in your browser. this phone gets an app password of its own, listed as gemstone under devices & sessions in nextcloud's security settings.",
        Modifier.gemItem(slot++),
    )
    // A new address lets go of any line about the last try, and stops a sign-in waiting on the
    // old one, so neither the lines nor the plain-http warning speak of an address no longer shown.
    val edit = { typed: String ->
        address = typed
        said = null
        nextcloud.dismissEnded()
        if (nextcloud.signIn.value is Nextcloud.SignIn.Waiting) nextcloud.stopSignIn()
    }
    GemTextBox(address, edit, "server address", Modifier.gemItem(slot++), kind = EntryKind.Address)
    // Always present, so what is below does not jump as the address is typed.
    FormNote(if (address.isNotBlank() && ServerAddress.isPlain(address)) "not https: your app password crosses the network unencrypted" else "", Modifier.gemItem(slot++))
    val line = said ?: (signIn as? Nextcloud.SignIn.Ended)?.line
    FormNote(line.orEmpty(), Modifier.gemItem(slot++).announced())
    Spacer(Modifier.height(gemUnits(8f)))
    if (waiting == null) {
        GemWideButton(GemIcon.Forward, if (busy) "asking the server…" else "sign in in the browser", Modifier.gemItem(slot), enabled = !busy && address.isNotBlank()) {
            busy = true
            said = null
            val asked = address
            scope.launch {
                val start = nextcloud.startSignIn(asked)
                when {
                    // The address was changed while the server was asked: that sign-in is not for it.
                    address != asked -> nextcloud.stopSignIn()
                    start is Nextcloud.Start.Open -> if (!openPage(context, start.page)) {
                        nextcloud.stopSignIn()
                        said = noBrowser
                    }
                    start is Nextcloud.Start.Problem -> said = start.line
                }
                busy = false
            }
        }
    } else {
        FormNote("waiting for you to grant access in the browser. this page signs in by itself once you have; the server keeps the sign-in open for twenty minutes.", Modifier.gemItem(slot++).announced())
        Spacer(Modifier.height(gemUnits(16f)))
        SettingRow("open the sign-in page again", Modifier.gemItem(slot++)) { if (!openPage(context, waiting.page)) said = noBrowser }
        SettingRow("stop signing in", Modifier.gemItem(slot)) { nextcloud.stopSignIn() }
    }
}
