package io.github.xerootg.zunelauncher.market

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.MarketAlbum
import io.github.xerootg.zunelauncher.media.MarketProvider
import io.github.xerootg.zunelauncher.media.ShelfAsk
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.HoldTiming
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.music.EmptyLine
import io.github.xerootg.zunelauncher.music.ListGap
import io.github.xerootg.zunelauncher.music.LoadingLine
import io.github.xerootg.zunelauncher.music.rememberPlace
import io.github.xerootg.zunelauncher.ui.ZunePivot
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.zuneUnits

/** The music section's line while no catalogue offers music, over the row that leads to adding one. */
internal const val NoMusicCatalogue = "music here comes from your music servers: add one to see what is new on it"

/**
 * The music section: a twist of new releases as a grid of covers, picks as wide tiles, playlists
 * as a grid of covers where some catalogue has them, the two charts, each a row that opens its
 * own page, and while signed in to a catalogue that has one, the owner's library, a row for each
 * of its shelves. Every catalogue with music has its part of each shelf, one after another under its
 * name. With none, one line says what to add, over a row that leads to the page where servers are
 * added.
 */
@Composable
fun MarketMusicScreen(app: ZuneApp, open: (Screen, HeroOrigin?) -> Unit) {
    val providers = rememberProviders(app)
    val withMusic = providers.filter { it.music != null }
    val withPlaylists = withMusic.filter { it.music?.offersPlaylists == true }
    val libraries = rememberLibraries(providers)
    val sections = listOf("new releases", "picks") + (if (withPlaylists.isEmpty()) emptyList() else listOf("playlists")) + "charts" +
        (if (libraries.providers.isEmpty()) emptyList() else listOf("library"))
    val actions = rememberMarketActions(app, open)
    val ready = rememberSourcesReady(app)
    val pager = rememberSectionPager(sections)
    Box(Modifier.fillMaxSize()) {
        MarketBackdrop(rememberBackdropPicture(providers))
        ZuneScreen("music", contentTop = 65f, contentRise = 0f) {
            if (withMusic.isEmpty()) {
                StripPageLine {
                    if (!ready) return@StripPageLine LoadingLine()
                    Column {
                        EmptyLine(NoMusicCatalogue, Modifier.zuneItem(0))
                        ZuneRow(title = "add a music server", detail = "settings, under media sources", modifier = Modifier.zuneItem(1)) {
                            open(Screen.Sources, null)
                        }
                    }
                }
                return@ZuneScreen
            }
            HoldTiming {
                ZunePivot(sections, stripMoves = StoreStripMoves, pager = pager) { page ->
                    when (sections[page]) {
                        "new releases" -> CoverGrid(app, "new releases", "nothing new here", withMusic, actions) { provider, ask -> provider.music?.newReleases(ask) }
                        // Picks and playlists come from a home page made for whoever is signed in.
                        "picks" -> Picks(app, withMusic, actions, libraries.revision)
                        "playlists" -> CoverGrid(app, "playlists", "no playlists here", withPlaylists, actions, libraries.revision) { provider, ask -> provider.music?.playlists(ask) }
                        "library" -> LibraryRows(open)
                        else -> Charts(open)
                    }
                }
            }
        }
    }
}

/**
 * The pager for [sections], holding its place by section name: the playlists section appearing or
 * going while the page is kept would otherwise leave the page in view on its neighbour.
 */
@Composable
private fun rememberSectionPager(sections: List<String>): PagerState {
    val pager = rememberPagerState { sections.size }
    var shown by rememberSaveable { mutableStateOf(sections.first()) }
    // Back on the named section first, then following the pager by this list's names; started
    // afresh for each new list, so a page number is never read against the wrong one.
    LaunchedEffect(sections) {
        val at = sections.indexOf(shown)
        if (at >= 0 && at != pager.currentPage) pager.scrollToPage(at)
        snapshotFlow { pager.currentPage }.collect { page -> sections.getOrNull(page)?.let { shown = it } }
    }
    return pager
}

/** A shelf of albums as a grid of covers, two across: the new releases, and the playlists. */
@Composable
private fun CoverGrid(app: ZuneApp, name: String, empty: String, providers: List<MarketProvider>, actions: MarketActions, copy: Any? = null, ask: ShelfAsk<MarketAlbum>) {
    val shelf = rememberShelf(name, providers, copy = copy, ask = ask)
    val recovery = rememberRecovery(app, actions.open)
    Listing {
        shelfParts(shelf, empty = empty, none = NoMusicCatalogue, recovery = recovery) { part ->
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
private fun Picks(app: ZuneApp, providers: List<MarketProvider>, actions: MarketActions, copy: Any?) {
    val shelf = rememberShelf("picks", providers, copy = copy) { provider, page -> provider.music?.picks(page) }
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
        item { Spacer(Modifier.height(zuneUnits(ListGap))) }
        item { NameRow("top albums", albums) { open(Screen.MarketTopAlbums, HeroOrigin("market-top-albums", albums.rect)) } }
        item { NameRow("top songs", songs) { open(Screen.MarketTopSongs, HeroOrigin("market-top-songs", songs.rect)) } }
    }
}
