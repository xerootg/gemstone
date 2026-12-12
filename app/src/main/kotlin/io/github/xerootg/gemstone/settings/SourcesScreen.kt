package io.github.xerootg.gemstone.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.motion.HoldTiming
import io.github.xerootg.gemstone.sources.Account
import io.github.xerootg.gemstone.sources.Sources
import io.github.xerootg.gemstone.sources.feeds.FeedSource
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.MenuAction
import io.github.xerootg.gemstone.ui.SettingRow
import io.github.xerootg.gemstone.ui.SettingLink

/**
 * Where music and video come from: the phone itself, the podcasts subscribed to by feed address,
 * each signed-in server with how it is doing, and a row to add each kind of server. Tapping a
 * server opens its sign-in to change it; holding it offers sign out. Later kinds of server join
 * this list as further accounts. There is one podcast sync account at most, one Home
 * Assistant server and one Immich server, so each row is greyed while there is one, saying why.
 */
@Composable
fun SourcesScreen(app: GemApp, requestMusic: () -> Unit, onOpen: (Screen, HeroOrigin?) -> Unit) {
    val local by app.localMedia.access.collectAsState()
    val accounts by app.sources.accounts.collectAsState()
    // Read as a flow: signing in again with the same details makes a new source for an
    // unchanged account, and the row must follow the new one.
    val servers by app.sources.servers.collectAsState()
    val overlay = LocalOverlay.current
    val sync = accounts.firstOrNull { it.kind == Account.GPODDER }
    val homeAssistant = accounts.firstOrNull { it.kind == Account.HOME_ASSISTANT }
    val immich = accounts.firstOrNull { it.kind == Account.IMMICH }
    // A page of settings like the others, so its rows are the ones the row that opened it has.
    HoldTiming {
        SettingPageFrame("media sources") {
            SettingRow(
                Sources.LOCAL_LABEL,
                detail = if (local.audio) "the music on this phone is listed" else "tap to allow music access",
                onClick = if (local.audio) ({}) else requestMusic,
            )
            SettingLink(FeedSource.LABEL, detail = "podcasts subscribed to by feed address on this phone; tap to add or remove them") {
                onOpen(Screen.Feeds, it)
            }
            for (account in accounts) key(account.id) {
                val access = servers[account.id]?.access?.collectAsState()?.value
                SettingLink(
                    account.label,
                    key = account.id,
                    detail = account.summary(access?.trouble),
                    onLongClick = {
                        overlay.show(account.label, listOf(MenuAction("sign out") { app.sources.remove(account.id) }))
                    },
                ) { onOpen(Screen.Account(account.id, account.kind), it) }
            }
            SettingLink("add a music server", title = AddServer, detail = "navidrome, or another server with the subsonic api") {
                onOpen(Screen.Account(null, Account.SUBSONIC), it)
            }
            SettingLink("add a film and television server", title = AddServer, detail = "jellyfin") { onOpen(Screen.Account(null, Account.JELLYFIN), it) }
            SettingLink("add an audiobook and podcast server", title = AddServer, detail = "audiobookshelf") { onOpen(Screen.Account(null, Account.AUDIOBOOKSHELF), it) }
            SettingLink(
                "add a pictures server",
                title = AddServer,
                detail = if (immich == null) "immich, for the pictures page" else null,
                blocked = immich?.let { "one immich server at a time: sign out of ${it.label} first" },
            ) { onOpen(Screen.Account(null, Account.IMMICH), it) }
            SettingLink(
                "add a podcast sync server",
                title = AddServer,
                detail = if (sync == null) "gpodder.net, or another server with the gpodder api" else null,
                blocked = sync?.let { "one sync account at a time: sign out of ${it.label} first" },
            ) { onOpen(Screen.Account(null, Account.GPODDER), it) }
            SettingLink(
                "add a home assistant server",
                title = AddServer,
                detail = if (homeAssistant == null) "for its scenes and door locks on the automation page" else null,
                blocked = homeAssistant?.let { "one home assistant server at a time: sign out of ${it.label} first" },
            ) { onOpen(Screen.Account(null, Account.HOME_ASSISTANT), it) }
        }
    }
}
