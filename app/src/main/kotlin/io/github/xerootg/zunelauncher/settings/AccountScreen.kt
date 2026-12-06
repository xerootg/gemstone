package io.github.xerootg.zunelauncher.settings

import androidx.compose.foundation.lazy.rememberLazyListState
import io.github.xerootg.zunelauncher.ui.scrollBar
import android.os.Build
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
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
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ZuneTextBox
import io.github.xerootg.zunelauncher.ui.ZuneWideButton
import io.github.xerootg.zunelauncher.ui.listFoot
import io.github.xerootg.zunelauncher.ui.zuneUnits
import kotlinx.coroutines.launch

/**
 * Signing in to a server of [kind]: its address, the user name, and a password, or for a
 * Subsonic server such as Navidrome or an Audiobookshelf server an API key instead. A Jellyfin
 * server takes a password only, exchanged for a token. A gpodder sync server takes a password
 * only, which is kept sealed since its API has no lasting token, and the name this phone goes by
 * there. A Home Assistant server, for the automation page, takes no user name, only a long-lived
 * access token, kept sealed, and an Immich server, for the pictures page, likewise only an API key
 * made in Immich. A new account when [id] is null, otherwise the saved one, whose address, user name and
 * device name are filled in; the password is always typed afresh, since it is never shown.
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
    val gpodder = kind == Account.GPODDER
    // A Home Assistant server takes a long-lived access token and no user name.
    val homeAssistant = kind == Account.HOME_ASSISTANT
    // An Immich server takes an API key made there, and no user name either.
    val immich = kind == Account.IMMICH
    // Named after the phone until the owner names it otherwise.
    var device by remember { mutableStateOf(existing?.device?.takeIf { it.isNotEmpty() } ?: Build.MODEL.lowercase()) }
    var useKey by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val secretName = when {
        homeAssistant -> "long-lived access token"
        useKey || immich -> "api key"
        else -> "password"
    }
    // What still has to be typed before signing in can work, said where the button is greyed.
    val missing = when {
        address.isBlank() -> "type the server address to sign in"
        !useKey && !homeAssistant && !immich && user.isBlank() -> "type the user name to sign in"
        secret.isEmpty() -> "type the $secretName to sign in"
        gpodder && device.isBlank() -> "type a device name to sign in"
        else -> null
    }
    val ready = !busy && missing == null
    // The rows after the device name's box arrive one step later where it is shown.
    val extra = if (gpodder) 1 else 0

    // Opened from the media sources, it starts where every settings page does.
    ZuneScreen(existing?.label ?: "add a server", contentTop = SettingsTop) {
        val list = rememberLazyListState()
        LazyColumn(
            Modifier.fillMaxSize().imePadding().scrollBar(list),
            list,
            contentPadding = PaddingValues(top = zuneUnits(SettingsLead), bottom = listFoot() + zuneUnits(SettingsTail)),
        ) {
            item(key = "about") {
                FormNote(
                    when {
                        jellyfin -> "a jellyfin server, for films and television"
                        audiobookshelf -> "an audiobookshelf server, for audiobooks and podcasts"
                        gpodder -> "a gpodder sync server, such as gpodder.net or one of your own, to keep podcast subscriptions and places in step with other apps"
                        homeAssistant -> "a home assistant server, for its scenes and door locks on the automation page"
                        immich -> "an immich server, for your albums and timeline on the pictures page"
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
                FormNote(
                    when {
                        !ServerAddress.isPlain(address) -> ""
                        homeAssistant -> "not https: the token and every action cross the network unencrypted"
                        immich -> "not https: the key and your pictures cross the network unencrypted"
                        else -> "not https: the sign-in and what you play cross the network unencrypted"
                    },
                    Modifier.zuneItem(2),
                )
            }
            if (!homeAssistant && !immich) item(key = "user") {
                ZuneTextBox(
                    user,
                    { user = it; problem = null },
                    if (useKey) "user name, only to show beside the server" else "user name",
                    Modifier.zuneItem(3),
                    kind = EntryKind.Name,
                )
            }
            item(key = "way") {
                // Jellyfin and gpodder servers have no key a user can make for themselves: the
                // choice stays in its place, greyed, saying so.
                val way = when {
                    homeAssistant -> "a long-lived access token"
                    immich -> "an api key, kept sealed on this phone"
                    jellyfin -> "a password, exchanged for a token and then forgotten; jellyfin signs in no other way here"
                    gpodder -> "a password, kept sealed on this phone"
                    audiobookshelf && useKey -> "an api key made on the server under settings, api keys; tap for a password"
                    audiobookshelf -> "a password, exchanged for a token and then forgotten; tap for an api key"
                    useKey -> "an api key made on the server, for servers that offer them; tap for a password"
                    else -> "a password, exchanged for a token where the server allows it; tap for an api key"
                }
                val fixed = jellyfin || gpodder || homeAssistant || immich
                SettingRow(
                    "sign in with",
                    Modifier.zuneItem(4),
                    detail = way.takeUnless { fixed },
                    blocked = way.takeIf { fixed },
                ) { useKey = !useKey; problem = null }
            }
            // The longer explanations go in a note, which has room for three lines.
            if (homeAssistant || gpodder || immich) item(key = "wayNote") {
                FormNote(
                    when {
                        homeAssistant -> "make one in home assistant on your profile page, under security, and paste it below"
                        immich -> "make one in immich under account settings, api keys, and paste it below"
                        else -> "the gpodder api signs every call with it and has no lasting token"
                    },
                    Modifier.zuneItem(4),
                )
            }
            item(key = "secret") {
                ZuneTextBox(secret, { secret = it; problem = null }, secretName, Modifier.zuneItem(5), kind = EntryKind.Secret)
            }
            if (gpodder) {
                item(key = "device") {
                    ZuneTextBox(device, { device = it; problem = null }, "device name, as this phone shows on the server", Modifier.zuneItem(6), kind = EntryKind.Name)
                }
            }
            item(key = "status") {
                // Above the button, where it stays in sight with the keyboard up: why signing in
                // failed, or what it still needs. Always present, so the button does not jump.
                FormNote(problem ?: missing.takeUnless { busy }.orEmpty(), Modifier.zuneItem(6 + extra))
            }
            item(key = "go") {
                Spacer(Modifier.height(zuneUnits(8f)))
                ZuneWideButton(ZuneIcon.Add, if (busy) "signing in…" else "sign in", Modifier.zuneItem(7 + extra), enabled = ready) {
                    busy = true
                    problem = null
                    scope.launch {
                        problem = when {
                            jellyfin -> app.sources.signInJellyfin(existing?.id, address, user.trim(), secret)
                            audiobookshelf -> app.sources.signInAudiobookshelf(existing?.id, address, user.trim(), secret, useKey)
                            gpodder -> app.sources.signInGpodder(existing?.id, address, user.trim(), secret, device)
                            homeAssistant -> app.automation.signIn(existing?.id, address, secret)
                            immich -> app.sources.signInImmich(existing?.id, address, secret)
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
                    SettingRow("sign out", Modifier.zuneItem(8 + extra), detail = "forgets this server and its sign-in on this phone") {
                        app.sources.remove(existing.id)
                        back()
                    }
                }
            }
        }
    }
}

/**
 * A dimmed line of explanation in a form, on as many lines as it needs: the paragraph type the
 * settings pages explain themselves in, 8 units clear of what is above and below it.
 */
@Composable
fun FormNote(text: String, modifier: Modifier = Modifier) {
    SettingHint(text, modifier.padding(bottom = zuneUnits(8f)), top = 8f)
}
