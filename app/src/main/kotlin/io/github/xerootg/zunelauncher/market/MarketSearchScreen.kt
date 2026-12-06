package io.github.xerootg.zunelauncher.market

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.MarketAlbum
import io.github.xerootg.zunelauncher.offline.rememberOnPhone
import io.github.xerootg.zunelauncher.media.MarketProvider
import io.github.xerootg.zunelauncher.media.ShelfAsk
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.HoldTiming
import io.github.xerootg.zunelauncher.motion.zuneContent
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.music.EmptyLine
import io.github.xerootg.zunelauncher.music.LoadingLine
import io.github.xerootg.zunelauncher.music.PictureRow
import io.github.xerootg.zunelauncher.music.SongRow
import io.github.xerootg.zunelauncher.music.rememberPlace
import io.github.xerootg.zunelauncher.ui.ZunePivot
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.rememberPullDown

private const val NoSearch = "none of your catalogues can be searched: add a music server to search it"
private const val NothingFound = "nothing found"

/**
 * What every catalogue that can be searched found for [query]: a twist of albums, artists and
 * songs where some catalogue searches music, playlists where some catalogue searches them, and
 * apps where some catalogue searches apps, each
 * catalogue's results one after another under its name, with the words searched for under the
 * strip. An artist in the library opens their page; one that is not stays in its place, greyed,
 * saying so. The albums hold still as a page opened from them arrives; the other sections move as
 * content does. With nothing to search, one line says what to add, over a row that leads to where
 * it is added.
 */
@Composable
fun MarketSearchScreen(app: ZuneApp, query: String, open: (Screen, HeroOrigin?) -> Unit) {
    val providers = rememberProviders(app)
    val searchable = providers.filter { it.search != null }
    val playlistSearchable = searchable.filter { it.search?.searchesPlaylists == true }
    val appSearchable = providers.filter { it.apps != null }
    val sections = (if (searchable.isEmpty()) emptyList() else listOf("albums", "artists", "songs")) +
        (if (playlistSearchable.isEmpty()) emptyList() else listOf("playlists")) +
        (if (appSearchable.isEmpty()) emptyList() else listOf("apps"))
    val actions = rememberMarketActions(app, open)
    val ready = rememberSourcesReady(app)
    val pager = rememberPagerState { sections.size }
    Box(Modifier.fillMaxSize()) {
        MarketBackdrop(rememberBackdropPicture(providers))
        ZuneScreen("search", contentTop = 65f, contentMotion = { zuneContent(0f, stillLeavingForward = { sections.getOrNull(pager.currentPage) == "albums" }) }) {
            if (sections.isEmpty()) return@ZuneScreen StripPageLine { if (ready) NothingSearchable(open) else LoadingLine() }
            HoldTiming {
                ZunePivot(sections, stripMoves = StoreStripMoves, caption = query, pager = pager) { page ->
                    when (sections[page]) {
                        "albums" -> Albums(app, "albums", searchable, query, actions) { provider, page -> provider.search?.albums(query, page) }
                        "playlists" -> Albums(app, "playlists", playlistSearchable, query, actions) { provider, page -> provider.search?.playlists(query, page) }
                        "artists" -> Artists(app, searchable, query, open)
                        "songs" -> Songs(app, searchable, query, actions)
                        else -> Apps(app, appSearchable, query, open)
                    }
                }
            }
        }
    }
}

// With F-Droid always searching apps this is not reached today; it stays for when catalogues can be switched off.
@Composable
private fun NothingSearchable(open: (Screen, HeroOrigin?) -> Unit) {
    Column {
        EmptyLine(NoSearch, Modifier.zuneItem(0))
        ZuneRow(title = "add a music server", detail = "settings, under media sources", modifier = Modifier.zuneItem(1)) {
            open(Screen.Sources, null)
        }
    }
}

/** Albums found, or playlists, which are listed as albums: a row each, opening its page. */
@Composable
private fun Albums(app: ZuneApp, name: String, providers: List<MarketProvider>, query: String, actions: MarketActions, ask: ShelfAsk<MarketAlbum>) {
    val shelf = rememberShelf(name, providers, query, ask = ask)
    val recovery = rememberRecovery(app, actions.open)
    Listing {
        shelfParts(shelf, empty = NothingFound, none = NoSearch, recovery = recovery) { part ->
            items(part.items) { album ->
                val name = rememberPlace()
                val cover = rememberPlace()
                PictureRow(album.title, album.artist, album.artwork, Modifier, name, cover, onLongClick = { actions.albumMenu(part.provider, album) }) {
                    actions.openAlbum(part.provider, album, HeroOrigin("market-album-${part.provider.id}-${album.key}", name.rect, cover.rect))
                }
            }
        }
    }
}

@Composable
private fun Artists(app: ZuneApp, providers: List<MarketProvider>, query: String, open: (Screen, HeroOrigin?) -> Unit) {
    val shelf = rememberShelf("artists", providers, query) { provider, page -> provider.search?.artists(query, page) }
    val recovery = rememberRecovery(app, open)
    Listing {
        shelfParts(shelf, empty = NothingFound, none = NoSearch, recovery = recovery) { part ->
            items(part.items) { found ->
                val place = rememberPlace()
                val artist = found.artist
                NameRow(found.name, place, blocked = if (artist == null) "not in your library" else null) {
                    artist?.let { open(Screen.MusicArtist(it), HeroOrigin(it.id.encoded, place.rect)) }
                }
            }
        }
    }
}

@Composable
private fun Songs(app: ZuneApp, providers: List<MarketProvider>, query: String, actions: MarketActions) {
    val shelf = rememberShelf("songs", providers, query) { provider, page -> provider.search?.songs(query, page) }
    val recovery = rememberRecovery(app, actions.open)
    val onPhone = app.offline.rememberOnPhone()
    Listing {
        shelfParts(shelf, empty = NothingFound, none = NoSearch, recovery = recovery) { part ->
            items(part.items) { song ->
                SongRow(
                    title = song.title,
                    detail = listOf(song.artist, song.album).filter { it.isNotBlank() }.joinToString(" · "),
                    onPhone = song.track?.id?.let(onPhone) == true,
                    onLongClick = { actions.songMenu(song) },
                    onClick = { actions.openSong(part.provider, song, null) },
                )
            }
        }
    }
}

/**
 * The apps every app catalogue found, as the apps section lists them. As there, an old copy is
 * brought up to date when the section is shown, and any copy when the list is pulled down.
 */
@Composable
private fun Apps(app: ZuneApp, providers: List<MarketProvider>, query: String, open: (Screen, HeroOrigin?) -> Unit) {
    val revision = rememberAppsRevision(providers)
    val shelf = rememberShelf("apps", providers, query, copy = revision) { provider, page -> provider.apps?.search(query, page) }
    val recovery = rememberRecovery(app, open)
    LaunchedEffect(providers) { providers.forEach { it.apps?.freshen(force = false) } }
    val pull = rememberPullDown { providers.forEach { it.apps?.freshen(force = true) } }
    Column(Modifier.fillMaxSize().nestedScroll(pull)) {
        CatalogueLines(providers)
        Listing {
            shelfParts(shelf, empty = NothingFound, none = NoAppCatalogue, recovery = recovery, pullable = true) { part -> appRows(part, open) }
        }
    }
}
