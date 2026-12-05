package io.github.xerootg.zunelauncher.settings

import androidx.compose.foundation.lazy.rememberLazyListState
import io.github.xerootg.zunelauncher.ui.AllLines
import io.github.xerootg.zunelauncher.ui.scrollBar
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
import io.github.xerootg.zunelauncher.sources.feeds.FeedSource
import io.github.xerootg.zunelauncher.ui.LocalOverlay
import io.github.xerootg.zunelauncher.ui.MenuAction
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneScreen

/**
 * Where music and video come from: the phone itself, the podcasts subscribed to by feed address,
 * each signed-in server with how it is doing, and a row to add each kind of server. Tapping a
 * server opens its sign-in to change it; holding it offers sign out. Later kinds of server join
 * this list as further accounts. There is one podcast sync account at most, and one Home
 * Assistant server, so each row is greyed while there is one, saying why.
 */
@Composable
fun SourcesScreen(app: ZuneApp, requestMusic: () -> Unit, onOpen: (Screen) -> Unit) {
    val local by app.localMedia.access.collectAsState()
    val accounts by app.sources.accounts.collectAsState()
    // Read as a flow: signing in again with the same details makes a new source for an
    // unchanged account, and the row must follow the new one.
    val servers by app.sources.servers.collectAsState()
    val overlay = LocalOverlay.current
    val sync = accounts.firstOrNull { it.kind == Account.GPODDER }
    val homeAssistant = accounts.firstOrNull { it.kind == Account.HOME_ASSISTANT }
    ZuneScreen("media sources") {
        val list = rememberLazyListState()
        LazyColumn(Modifier.fillMaxSize().scrollBar(list), list, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            item {
                ZuneRow(
                    Sources.LOCAL_LABEL,
                    Modifier.zuneItem(0),
                    detail = if (local.audio) "the music on this phone is listed" else "tap to allow music access",
                    detailLines = AllLines,
                    onClick = if (local.audio) ({}) else requestMusic,
                )
            }
            item {
                ZuneRow(
                    FeedSource.LABEL,
                    Modifier.zuneItem(1),
                    detail = "podcasts subscribed to by feed address on this phone; tap to add or remove them",
                    detailLines = AllLines,
                ) { onOpen(Screen.Feeds) }
            }
            itemsIndexed(accounts, key = { _, it -> it.id }) { index, account ->
                val access = servers[account.id]?.access?.collectAsState()?.value
                ZuneRow(
                    account.label,
                    Modifier.zuneItem(index + 2),
                    detail = account.summary(access?.trouble),
                    detailLines = AllLines,
                    onLongClick = {
                        overlay.show(account.label, listOf(MenuAction("sign out") { app.sources.remove(account.id) }))
                    },
                ) { onOpen(Screen.Account(account.id, account.kind)) }
            }
            item {
                ZuneRow(
                    "add a music server",
                    Modifier.zuneItem(accounts.size + 2),
                    detail = "navidrome, or another server with the subsonic api",
                    detailLines = AllLines,
                ) { onOpen(Screen.Account(null, Account.SUBSONIC)) }
            }
            item {
                ZuneRow(
                    "add a film and television server",
                    Modifier.zuneItem(accounts.size + 3),
                    detail = "jellyfin",
                ) { onOpen(Screen.Account(null, Account.JELLYFIN)) }
            }
            item {
                ZuneRow(
                    "add an audiobook and podcast server",
                    Modifier.zuneItem(accounts.size + 4),
                    detail = "audiobookshelf",
                ) { onOpen(Screen.Account(null, Account.AUDIOBOOKSHELF)) }
            }
            item {
                ZuneRow(
                    "add a podcast sync server",
                    Modifier.zuneItem(accounts.size + 5),
                    enabled = sync == null,
                    detail = if (sync == null) {
                        "gpodder.net, or another server with the gpodder api"
                    } else {
                        "one sync account at a time: sign out of ${sync.label} first"
                    },
                    detailLines = AllLines,
                ) { onOpen(Screen.Account(null, Account.GPODDER)) }
            }
            item {
                ZuneRow(
                    "add a home assistant server",
                    Modifier.zuneItem(accounts.size + 6),
                    enabled = homeAssistant == null,
                    detail = if (homeAssistant == null) {
                        "for its scenes and door locks on the automation page"
                    } else {
                        "one home assistant server at a time: sign out of ${homeAssistant.label} first"
                    },
                ) { onOpen(Screen.Account(null, Account.HOME_ASSISTANT)) }
            }
        }
    }
}
