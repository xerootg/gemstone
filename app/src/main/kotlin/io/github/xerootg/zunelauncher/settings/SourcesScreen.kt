package io.github.xerootg.zunelauncher.settings

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.sources.Account
import io.github.xerootg.zunelauncher.sources.Sources
import io.github.xerootg.zunelauncher.ui.LocalOverlay
import io.github.xerootg.zunelauncher.ui.MenuAction
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneScreen

/**
 * Where music and video come from: the phone itself, each signed-in server with how it is doing,
 * and a row to add each kind of server. Tapping a server opens its sign-in to change it; holding
 * it offers sign out. Later kinds of server join this list as further accounts.
 */
@Composable
fun SourcesScreen(app: ZuneApp, requestMusic: () -> Unit, onOpen: (Screen) -> Unit) {
    val local by app.localMedia.access.collectAsState()
    val accounts by app.sources.accounts.collectAsState()
    // Read as a flow: signing in again with the same details makes a new source for an
    // unchanged account, and the row must follow the new one.
    val servers by app.sources.servers.collectAsState()
    val overlay = LocalOverlay.current
    ZuneScreen("media sources") {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            item {
                ZuneRow(
                    Sources.LOCAL_LABEL,
                    Modifier.zuneItem(0),
                    detail = if (local.audio) "the music on this phone is listed" else "tap to allow music access",
                    onClick = if (local.audio) ({}) else requestMusic,
                )
            }
            itemsIndexed(accounts, key = { _, it -> it.id }) { index, account ->
                val access = servers[account.id]?.access?.collectAsState()?.value
                ZuneRow(
                    account.label,
                    Modifier.zuneItem(index + 1),
                    detail = account.summary(access?.trouble),
                    onLongClick = {
                        overlay.show(account.label, listOf(MenuAction("sign out") { app.sources.remove(account.id) }))
                    },
                ) { onOpen(Screen.Account(account.id, account.kind)) }
            }
            item {
                ZuneRow(
                    "add a music server",
                    Modifier.zuneItem(accounts.size + 1),
                    detail = "navidrome, or another server with the subsonic api",
                ) { onOpen(Screen.Account(null, Account.SUBSONIC)) }
            }
            item {
                ZuneRow(
                    "add a film and television server",
                    Modifier.zuneItem(accounts.size + 2),
                    detail = "jellyfin",
                ) { onOpen(Screen.Account(null, Account.JELLYFIN)) }
            }
            item {
                ZuneRow(
                    "add an audiobook and podcast server",
                    Modifier.zuneItem(accounts.size + 3),
                    detail = "audiobookshelf",
                ) { onOpen(Screen.Account(null, Account.AUDIOBOOKSHELF)) }
            }
        }
    }
}
