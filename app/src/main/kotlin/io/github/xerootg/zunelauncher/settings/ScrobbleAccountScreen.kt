package io.github.xerootg.zunelauncher.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.motion.BackWhenDone
import io.github.xerootg.zunelauncher.motion.LocalBack
import io.github.xerootg.zunelauncher.motion.LocalInFront
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.scrobbling.ScrobbleSettings
import io.github.xerootg.zunelauncher.sources.ServerAddress
import io.github.xerootg.zunelauncher.ui.EntryKind
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ZuneTextBox
import io.github.xerootg.zunelauncher.ui.ZuneWideButton
import io.github.xerootg.zunelauncher.ui.scrollBar
import io.github.xerootg.zunelauncher.ui.listFoot
import io.github.xerootg.zunelauncher.ui.zuneUnits
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * The ListenBrainz account plays are reported to: the owner's user token and, for a server of
 * their own that answers the same API, its address (empty for the public service). Saving checks
 * the token with the server before anything is kept, and says in one line whose it is or why it
 * was turned down; the token is then kept sealed and never shown again, so it is always typed
 * afresh. The token typed lives only in this page's memory and is lost if the page is rebuilt
 * (the phone turned, the app stopped behind it); the address typed is kept through that.
 */
@Composable
fun ScrobbleAccountScreen(app: ZuneApp) {
    val scrobbling = app.scrobbling
    val saved by scrobbling.settings.signedIn.collectAsState()
    val back by rememberUpdatedState(LocalBack.current)
    val inFront = LocalInFront.current
    val scope = rememberCoroutineScope()
    // The public service's address is left out, so the box shows the empty default.
    var address by rememberSaveable { mutableStateOf(saved?.address?.takeIf { it != ScrobbleSettings.DEFAULT_ADDRESS }.orEmpty()) }
    var token by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val leave = remember(inFront) { BackWhenDone(inFront) { back() } }
    var said by remember { mutableStateOf<String?>(null) }
    val missing = if (token.isBlank()) "type the user token to save it" else null

    // Opened from the scrobbling page, it starts where every settings page does.
    ZuneScreen("listenbrainz", contentTop = SettingsTop) {
        val list = rememberLazyListState()
        LazyColumn(
            Modifier.fillMaxSize().imePadding().scrollBar(list),
            list,
            contentPadding = PaddingValues(top = zuneUnits(SettingsLead), bottom = listFoot() + zuneUnits(SettingsTail)),
        ) {
            item(key = "about") {
                FormNote("copy your user token from your profile page on listenbrainz.org and paste it here.", Modifier.zuneItem(0))
            }
            item(key = "token") {
                ZuneTextBox(token, { token = it; said = null }, "user token", Modifier.zuneItem(1), kind = EntryKind.Secret)
            }
            item(key = "address") {
                ZuneTextBox(address, { address = it; said = null }, "server address, empty for listenbrainz.org", Modifier.zuneItem(2), kind = EntryKind.Address)
            }
            item(key = "plain") {
                // Always present, so what is below does not jump as the address is typed.
                FormNote(
                    if (address.isNotBlank() && ServerAddress.isPlain(address)) "not https: the token and what you play cross the network unencrypted" else "",
                    Modifier.zuneItem(3),
                )
            }
            item(key = "status") {
                // Above the button, in sight with the keyboard up: whose the token is, why it was
                // turned down, or what saving still needs. Always present, so the button stays put.
                FormNote(said ?: missing.takeUnless { busy }.orEmpty(), Modifier.zuneItem(4))
            }
            item(key = "go") {
                Spacer(Modifier.height(zuneUnits(8f)))
                ZuneWideButton(ZuneIcon.Add, if (busy) "checking…" else "save", Modifier.zuneItem(5), enabled = !busy && !leave.leaving && missing == null) {
                    busy = true
                    said = null
                    scope.launch {
                        val refused = scrobbling.signIn(address, token)
                        busy = false
                        said = refused ?: "saved: the token belongs to ${scrobbling.settings.signedIn.value?.user}"
                        if (refused == null) token = ""
                    }
                }
            }
            if (saved != null) {
                item(key = "forget") {
                    SettingRow(
                        "forget the token",
                        Modifier.zuneItem(6),
                        // Not while a token is being checked, which could save it again just after.
                        detail = if (busy) null else "stops reporting and forgets the token and any listens waiting, on this phone",
                        blocked = if (busy) "waits for the token check to finish" else null,
                    ) {
                        if (leave.start()) {
                            // Started even if the page goes in the same instant.
                            scope.launch(start = CoroutineStart.ATOMIC) {
                                scrobbling.forget()
                                leave.done()
                            }
                        }
                    }
                }
            }
        }
    }
}
