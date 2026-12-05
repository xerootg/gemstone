package io.github.xerootg.zunelauncher.market

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.MarketProvider
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.HoldTiming
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.music.EmptyLine
import io.github.xerootg.zunelauncher.music.LoadingLine
import io.github.xerootg.zunelauncher.music.rememberPlace
import io.github.xerootg.zunelauncher.ui.ZunePivot
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneScreen

/** The music section's line while no catalogue offers music, over the row that leads to adding one. */
internal const val NoMusicCatalogue = "music here comes from your music servers: add one to see what is new on it"

/**
 * The music section: a twist of new releases as a grid of covers, picks as wide tiles, and the
 * two charts, each a row that opens its own page. Every catalogue with music has its part of
 * each shelf, one after another under its name. With none, one line says what to add, over a row
 * that leads to the page where servers are added.
 */
@Composable
fun MarketMusicScreen(app: ZuneApp, open: (Screen, HeroOrigin?) -> Unit) {
    val providers = rememberProviders(app)
    val withMusic = providers.filter { it.music != null }
    val actions = rememberMarketActions(app, open)
    val ready = rememberSourcesReady(app)
    Box(Modifier.fillMaxSize()) {
        MarketBackdrop(rememberBackdropPicture(providers))
        ZuneScreen("music", contentTop = 65f, contentRise = 0f) {
            if (withMusic.isEmpty()) {
                if (!ready) return@ZuneScreen LoadingLine()
                Column {
                    EmptyLine(NoMusicCatalogue, Modifier.zuneItem(0))
                    ZuneRow(title = "add a music server", detail = "settings, under media sources", modifier = Modifier.zuneItem(1)) {
                        open(Screen.Sources, null)
                    }
                }
                return@ZuneScreen
            }
            HoldTiming {
                ZunePivot(listOf("new releases", "picks", "charts"), stripMoves = StoreStripMoves) { page ->
                    when (page) {
                        0 -> NewReleases(app, withMusic, actions)
                        1 -> Picks(app, withMusic, actions)
                        else -> Charts(open)
                    }
                }
            }
        }
    }
}

@Composable
private fun NewReleases(app: ZuneApp, providers: List<MarketProvider>, actions: MarketActions) {
    val shelf = rememberShelf("new releases", providers) { provider, page -> provider.music?.newReleases(page) }
    val recovery = rememberRecovery(app, actions.open)
    Listing {
        shelfParts(shelf, empty = "nothing new here", none = NoMusicCatalogue, recovery = recovery) { part ->
            items(part.items.chunked(2)) { pair ->
                Row {
                    for (album in pair) {
                        val cover = rememberPlace()
                        CoverCell(album, cover, onLongClick = { actions.albumMenu(part.provider, album) }) {
                            actions.openAlbum(part.provider, album, HeroOrigin("market-album-${part.provider.id}-${album.key}", null, cover.rect))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Picks(app: ZuneApp, providers: List<MarketProvider>, actions: MarketActions) {
    val shelf = rememberShelf("picks", providers) { provider, page -> provider.music?.picks(page) }
    val recovery = rememberRecovery(app, actions.open)
    Listing {
        shelfParts(shelf, empty = "no picks here", none = NoMusicCatalogue, recovery = recovery) { part ->
            items(part.items) { album ->
                val name = rememberPlace()
                PickTile(album, name, onLongClick = { actions.albumMenu(part.provider, album) }) {
                    actions.openAlbum(part.provider, album, HeroOrigin("market-album-${part.provider.id}-${album.key}", name.rect))
                }
            }
        }
    }
}

/** The two charts, each a row whose name grows into its page's header. */
@Composable
private fun Charts(open: (Screen, HeroOrigin?) -> Unit) {
    val albums = rememberPlace()
    val songs = rememberPlace()
    Listing {
        item { NameRow("top albums", albums) { open(Screen.MarketTopAlbums, HeroOrigin("market-top-albums", albums.rect)) } }
        item { NameRow("top songs", songs) { open(Screen.MarketTopSongs, HeroOrigin("market-top-songs", songs.rect)) } }
    }
}
