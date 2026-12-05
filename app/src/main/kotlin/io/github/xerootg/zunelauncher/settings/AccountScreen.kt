package io.github.xerootg.zunelauncher.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.motion.LocalBack
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.sources.Account
import io.github.xerootg.zunelauncher.sources.ServerAddress
import io.github.xerootg.zunelauncher.ui.EntryKind
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ZuneText
import io.github.xerootg.zunelauncher.ui.ZuneTextBox
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.ZuneWideButton
import io.github.xerootg.zunelauncher.ui.zuneUnits
import kotlinx.coroutines.launch

/**
 * Signing in to a server of [kind]: its address, the user name, and a password, or for a
 * Subsonic server such as Navidrome or an Audiobookshelf server an API key instead. A Jellyfin
 * server takes a password only, exchanged for a token. A new account when [id] is null, otherwise the saved one, whose address
 * and user name are filled in; the password is always typed afresh, since it was never kept.
 * Signing in proves the sign-in with the server before anything is saved, and the page says in
 * one line why when it does not work. What is typed lives only in this page's memory.
 */
@Composable
fun AccountScreen(app: ZuneApp, id: String?, kind: String) {
    val accounts by app.sources.accounts.collectAsState()
    val existing = remember(id) { accounts.firstOrNull { it.id == id } }
    val back = LocalBack.current
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf(existing?.address.orEmpty()) }
    var user by remember { mutableStateOf(existing?.user.orEmpty()) }
    var secret by remember { mutableStateOf("") }
    val jellyfin = kind == Account.JELLYFIN
    val audiobookshelf = kind == Account.AUDIOBOOKSHELF
    var useKey by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val secretName = if (useKey) "api key" else "password"
    // What still has to be typed before signing in can work, said where the button is greyed.
    val missing = when {
        address.isBlank() -> "type the server address to sign in"
        !useKey && user.isBlank() -> "type the user name to sign in"
        secret.isEmpty() -> "type the $secretName to sign in"
        else -> null
    }
    val ready = !busy && missing == null

    ZuneScreen(existing?.label ?: "add a server") {
        LazyColumn(
            Modifier.fillMaxSize().imePadding(),
            contentPadding = WindowInsets.navigationBars.asPaddingValues(),
        ) {
            item(key = "about") {
                Note(
                    when {
                        jellyfin -> "a jellyfin server, for films and television"
                        audiobookshelf -> "an audiobookshelf server, for audiobooks and podcasts"
                        else -> "a server with the subsonic api, such as navidrome"
                    },
                    Modifier.zuneItem(0),
                )
            }
            item(key = "address") {
                ZuneTextBox(address, { address = it; problem = null }, "server address", Modifier.zuneItem(1), kind = EntryKind.Address)
            }
            item(key = "plain") {
                // Always present, so the boxes below do not jump as the address is typed.
                Note(if (ServerAddress.isPlain(address)) "not https: the sign-in and what you play cross the network unencrypted" else "", Modifier.zuneItem(2))
            }
            item(key = "user") {
                ZuneTextBox(
                    user,
                    { user = it; problem = null },
                    if (useKey) "user name, only to show beside the server" else "user name",
                    Modifier.zuneItem(3),
                    kind = EntryKind.Name,
                )
            }
            item(key = "way") {
                // A Jellyfin server has no key a user can make for themselves: the choice stays
                // in its place, greyed, saying so.
                ZuneRow(
                    "sign in with",
                    Modifier.zuneItem(4),
                    enabled = !jellyfin,
                    detail = when {
                        jellyfin -> "a password, exchanged for a token and then forgotten; jellyfin signs in no other way here"
                        audiobookshelf && useKey -> "an api key made on the server under settings, api keys; tap for a password"
                        audiobookshelf -> "a password, exchanged for a token and then forgotten; tap for an api key"
                        useKey -> "an api key made on the server, for servers that offer them; tap for a password"
                        else -> "a password, exchanged for a token where the server allows it; tap for an api key"
                    },
                ) { useKey = !useKey; problem = null }
            }
            item(key = "secret") {
                ZuneTextBox(secret, { secret = it; problem = null }, secretName, Modifier.zuneItem(5), kind = EntryKind.Secret)
            }
            item(key = "status") {
                // Above the button, where it stays in sight with the keyboard up: why signing in
                // failed, or what it still needs. Always present, so the button does not jump.
                Note(problem ?: missing.takeUnless { busy }.orEmpty(), Modifier.zuneItem(6))
            }
            item(key = "go") {
                Spacer(Modifier.height(zuneUnits(8f)))
                ZuneWideButton(ZuneIcon.Add, if (busy) "signing in…" else "sign in", Modifier.zuneItem(7), enabled = ready) {
                    busy = true
                    problem = null
                    scope.launch {
                        problem = when {
                            jellyfin -> app.sources.signInJellyfin(existing?.id, address, user.trim(), secret)
                            audiobookshelf -> app.sources.signInAudiobookshelf(existing?.id, address, user.trim(), secret, useKey)
                            else -> app.sources.signInSubsonic(existing?.id, address, user.trim(), secret, useKey)
                        }
                        busy = false
                        if (problem == null) {
                            secret = ""
                            back()
                        }
                    }
                }
            }
            if (existing != null) {
                item(key = "out") {
                    ZuneRow("sign out", Modifier.zuneItem(8), detail = "forgets this server and its sign-in on this phone") {
                        app.sources.remove(existing.id)
                        back()
                    }
                }
            }
        }
    }
}

@Composable
private fun Note(text: String, modifier: Modifier = Modifier) {
    ZuneText(
        text,
        ZuneType.Detail,
        modifier.padding(horizontal = zuneUnits(8f), vertical = zuneUnits(8f)),
        color = LocalPalette.current.dim,
        maxLines = 3,
    )
}
