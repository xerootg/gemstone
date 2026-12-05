package io.github.xerootg.zunelauncher.market

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.MarketGenre
import io.github.xerootg.zunelauncher.media.MarketProvider
import io.github.xerootg.zunelauncher.media.MarketSong
import io.github.xerootg.zunelauncher.media.ShelfPart
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.HoldTiming
import io.github.xerootg.zunelauncher.motion.Settle
import io.github.xerootg.zunelauncher.motion.ZuneMotion
import io.github.xerootg.zunelauncher.music.PictureRow
import io.github.xerootg.zunelauncher.music.rememberPlace
import io.github.xerootg.zunelauncher.ui.ToolbarAction
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZunePivot
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ZuneToolbar
import io.github.xerootg.zunelauncher.ui.zuneUnits
import androidx.compose.animation.core.tween
import kotlinx.coroutines.launch

/** A genre picked on a chart's genre list, with the catalogue it belongs to. */
private class GenreChoice(val provider: MarketProvider, val genre: MarketGenre)

/**
 * The top albums: a twist of the chart and the genres. Picking a genre turns back to the chart,
 * now that genre's albums from its catalogue, named under the strip; "all genres" turns it back.
 */
@Composable
fun TopAlbumsScreen(app: ZuneApp, open: (Screen, HeroOrigin?) -> Unit) {
    val actions = rememberMarketActions(app, open)
    ChartPage(app, "top albums") { providers, choice ->
        val shelf = rememberShelf(providers, choice) { provider, page ->
            if (choice == null) provider.music?.topAlbums(page) else provider.music?.genreAlbums(choice.genre, page)
        }
        Listing {
            shelfParts(shelf, empty = "no albums here", none = NoMusicCatalogue, retry = app.sources::retry) { part ->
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
}

/**
 * The top songs: a twist of the chart and the genres, as for [TopAlbumsScreen]. The chart starts
 * with a play button for every song it has listed; a song opens its own page. Its rows answer a
 * hold sooner than library rows.
 */
@Composable
fun TopSongsScreen(app: ZuneApp, open: (Screen, HeroOrigin?) -> Unit) {
    val actions = rememberMarketActions(app, open)
    ChartPage(app, "top songs") { providers, choice ->
        val shelf = rememberShelf(providers, choice) { provider, page ->
            if (choice == null) provider.music?.topSongs(page) else provider.music?.genreSongs(choice.genre, page)
        }
        val listed = shelf.parts.orEmpty().flatMap(ShelfPart<MarketSong>::items)
        HoldTiming(ZuneMotion.SocialHoldMenu) {
            Listing {
                item {
                    ZuneToolbar(
                        listOf(ToolbarAction(ZuneIcon.Play, "play these songs", enabled = listed.any { it.track != null }) { actions.play(listed) }),
                        Modifier.padding(top = zuneUnits(16f)),
                    )
                }
                shelfParts(shelf, empty = "no songs here", none = NoMusicCatalogue, retry = app.sources::retry) { part ->
                    items(part.items) { song ->
                        val name = rememberPlace()
                        PictureSongRow(song, name, onLongClick = { actions.songMenu(song) }) {
                            actions.openSong(part.provider, song, HeroOrigin("market-song-${part.provider.id}-${song.key}", name.rect))
                        }
                    }
                }
            }
        }
    }
}

/**
 * A chart's page: the backdrop, the strip of the chart and its genres, and which genre the chart
 * shows, if one was picked.
 */
@Composable
private fun ChartPage(app: ZuneApp, title: String, chart: @Composable (List<MarketProvider>, GenreChoice?) -> Unit) {
    val providers = rememberProviders(app)
    val withMusic = providers.filter { it.music != null }
    var choice by remember { mutableStateOf<GenreChoice?>(null) }
    // A catalogue that went away takes its genre with it.
    val chosen = choice?.takeIf { picked -> withMusic.any { it.id == picked.provider.id } }
    val pager = rememberPagerState { 2 }
    val scope = rememberCoroutineScope()
    val pick: (GenreChoice?) -> Unit = {
        choice = it
        scope.launch { pager.toChart() }
    }
    Box(Modifier.fillMaxSize()) {
        MarketBackdrop(rememberBackdropPicture(providers))
        ZuneScreen(title, contentTop = 65f, contentRise = 0f) {
            HoldTiming {
                ZunePivot(listOf(title, "genres"), stripMoves = ChartStripMoves, caption = chosen?.genre?.name, pager = pager) { page ->
                    if (page == 0) {
                        chart(chosen?.let { listOf(it.provider) } ?: withMusic, chosen)
                    } else {
                        Genres(app, withMusic, chosen, pick)
                    }
                }
            }
        }
    }
}

private suspend fun PagerState.toChart() = animateScrollToPage(0, animationSpec = tween(ZuneMotion.SectionChange, easing = Settle.Soft))

/** Every catalogue's genres under its name, after a row for the whole chart; the chosen one is marked. */
@Composable
private fun Genres(app: ZuneApp, providers: List<MarketProvider>, chosen: GenreChoice?, pick: (GenreChoice?) -> Unit) {
    val shelf = rememberShelf(providers) { provider, page -> provider.music?.genres(page) }
    val all = rememberPlace()
    Listing {
        item { NameRow("all genres", all, highlight = chosen == null) { pick(null) } }
        genreRows(app, shelf, chosen, pick)
    }
}

private fun LazyListScope.genreRows(app: ZuneApp, shelf: Shelf<MarketGenre>, chosen: GenreChoice?, pick: (GenreChoice?) -> Unit) {
    shelfParts(shelf, empty = "no genres here", none = NoMusicCatalogue, retry = app.sources::retry) { part ->
        items(part.items) { genre ->
            val place = rememberPlace()
            val marked = chosen != null && chosen.provider.id == part.provider.id && chosen.genre.key == genre.key
            NameRow(genre.name, place, highlight = marked) { pick(GenreChoice(part.provider, genre)) }
        }
    }
}
