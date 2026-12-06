package io.github.xerootg.zunelauncher.market

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selectableGroup
import androidx.compose.ui.semantics.semantics
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.MarketGenre
import io.github.xerootg.zunelauncher.offline.rememberOnPhone
import io.github.xerootg.zunelauncher.media.MarketProvider
import io.github.xerootg.zunelauncher.media.MarketSong
import io.github.xerootg.zunelauncher.media.MusicShelves
import io.github.xerootg.zunelauncher.media.ShelfPart
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.HoldTiming
import io.github.xerootg.zunelauncher.motion.Settle
import io.github.xerootg.zunelauncher.motion.ZuneMotion
import io.github.xerootg.zunelauncher.motion.zuneContent
import io.github.xerootg.zunelauncher.music.PictureRow
import io.github.xerootg.zunelauncher.music.ListGap
import io.github.xerootg.zunelauncher.music.rememberPlace
import io.github.xerootg.zunelauncher.ui.ToolbarAction
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZunePivot
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ZuneToolbar
import io.github.xerootg.zunelauncher.ui.zuneUnits
import androidx.compose.animation.core.tween
import kotlinx.coroutines.launch

/** A genre picked on a chart's genre list, with the id of the catalogue it belongs to. */
private data class GenrePick(val providerId: String, val genre: MarketGenre)

/** Keeps the pick while the chart is covered by a page opened from it, and across the app being put away. */
private val GenrePickSaver = Saver<GenrePick?, ArrayList<String>>(
    save = { pick -> pick?.let { arrayListOf(it.providerId, it.genre.key, it.genre.name) } },
    restore = { GenrePick(it[0], MarketGenre(it[1], it[2])) },
)

/** The pick, with its catalogue as it is now. */
private class GenreChoice(val provider: MarketProvider, val genre: MarketGenre)

/**
 * The top albums: a twist of the chart and the genres. Picking a genre turns back to the chart,
 * now that genre's albums from its catalogue, named under the strip; "all genres" turns it back.
 */
@Composable
fun TopAlbumsScreen(app: ZuneApp, open: (Screen, HeroOrigin?) -> Unit) {
    val actions = rememberMarketActions(app, open)
    ChartPage(app, "top albums", open) { providers, choice ->
        val shelf = rememberShelf("chart", providers, choice?.genre) { provider, page ->
            if (choice == null) provider.music?.topAlbums(page) else provider.music?.genreAlbums(choice.genre, page)
        }
        val recovery = rememberRecovery(app, open)
        Listing {
            shelfParts(shelf, empty = "no albums here", none = NoMusicCatalogue, recovery = recovery) { part ->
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
    ChartPage(app, "top songs", open, genresFrom = { it.offersGenreSongs }) { providers, choice ->
        val shelf = rememberShelf("chart", providers, choice?.genre) { provider, page ->
            if (choice == null) provider.music?.topSongs(page) else provider.music?.genreSongs(choice.genre, page)
        }
        val recovery = rememberRecovery(app, open)
        val listed = shelf.parts.orEmpty().flatMap(ShelfPart<MarketSong>::items)
        val onPhone = app.offline.rememberOnPhone()
        HoldTiming(ZuneMotion.SocialHoldMenu) {
            Listing {
                // The toolbar's gap is the one the shelf's first heading or line hangs in, so the
                // rows start as close under it as a list's do under its top.
                item {
                    ZuneToolbar(
                        listOf(ToolbarAction(ZuneIcon.Play, "play these songs", enabled = listed.any { it.track != null }) { actions.play(listed) }),
                        Modifier.padding(top = zuneUnits(16f)),
                        gap = 0f,
                    )
                }
                shelfParts(shelf, empty = "no songs here", none = NoMusicCatalogue, recovery = recovery, lead = 0f) { part ->
                    items(part.items) { song ->
                        val name = rememberPlace()
                        PictureSongRow(song, name, onPhone = song.track?.id?.let(onPhone) == true, onLongClick = { actions.songMenu(song) }) {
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
 * shows, if one was picked. Only the catalogues [genresFrom] accepts list their genres, the ones
 * that can fill the chart for a genre. The chart holds still as a page opened from it arrives;
 * the genres move as content does.
 */
@Composable
private fun ChartPage(
    app: ZuneApp,
    title: String,
    open: (Screen, HeroOrigin?) -> Unit,
    genresFrom: (MusicShelves) -> Boolean = { true },
    chart: @Composable (List<MarketProvider>, GenreChoice?) -> Unit,
) {
    val providers = rememberProviders(app)
    val withMusic = providers.filter { it.music != null }
    val withGenres = withMusic.filter { provider -> provider.music?.let(genresFrom) == true }
    var picked by rememberSaveable(stateSaver = GenrePickSaver) { mutableStateOf<GenrePick?>(null) }
    // A catalogue that went away takes its genre with it.
    val chosen = picked?.let { pick -> withGenres.firstOrNull { it.id == pick.providerId }?.let { GenreChoice(it, pick.genre) } }
    val pager = rememberPagerState { 2 }
    val scope = rememberCoroutineScope()
    val pick: (GenreChoice?) -> Unit = {
        picked = it?.let { choice -> GenrePick(choice.provider.id, choice.genre) }
        scope.launch { pager.toChart() }
    }
    Box(Modifier.fillMaxSize()) {
        MarketBackdrop(rememberBackdropPicture(providers))
        ZuneScreen(title, contentTop = 65f, contentMotion = { zuneContent(0f, stillLeavingForward = { pager.currentPage == 0 }) }) {
            HoldTiming {
                ZunePivot(listOf(title, "genres"), stripMoves = ChartStripMoves, caption = chosen?.genre?.name, pager = pager) { page ->
                    if (page == 0) {
                        chart(chosen?.let { listOf(it.provider) } ?: withMusic, chosen)
                    } else {
                        Genres(app, withGenres, chosen, open, pick)
                    }
                }
            }
        }
    }
}

private suspend fun PagerState.toChart() = animateScrollToPage(0, animationSpec = tween(ZuneMotion.SectionChange, easing = Settle.Soft))

/** Every catalogue's genres under its name, after a row for the whole chart; the chosen one is marked. */
@Composable
private fun Genres(app: ZuneApp, providers: List<MarketProvider>, chosen: GenreChoice?, open: (Screen, HeroOrigin?) -> Unit, pick: (GenreChoice?) -> Unit) {
    val shelf = rememberShelf("genres", providers) { provider, page -> provider.music?.genres(page) }
    val recovery = rememberRecovery(app, open)
    val all = rememberPlace()
    // One group of which one is picked, to a screen reader.
    Listing(Modifier.semantics { selectableGroup() }) {
        item { Spacer(Modifier.height(zuneUnits(ListGap))) }
        item { NameRow("all genres", all, selected = chosen == null) { pick(null) } }
        genreRows(shelf, chosen, recovery, pick)
    }
}

private fun LazyListScope.genreRows(shelf: Shelf<MarketGenre>, chosen: GenreChoice?, recovery: Recovery, pick: (GenreChoice?) -> Unit) {
    shelfParts(shelf, empty = "no genres here", none = NoMusicCatalogue, recovery = recovery) { part ->
        items(part.items) { genre ->
            val place = rememberPlace()
            val marked = chosen != null && chosen.provider.id == part.provider.id && chosen.genre.key == genre.key
            NameRow(genre.name, place, selected = marked) { pick(GenreChoice(part.provider, genre)) }
        }
    }
}
