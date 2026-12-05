package io.github.xerootg.zunelauncher.market

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.MarketProvider
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.HoldTiming
import io.github.xerootg.zunelauncher.music.PictureRow
import io.github.xerootg.zunelauncher.music.SongRow
import io.github.xerootg.zunelauncher.music.rememberPlace
import io.github.xerootg.zunelauncher.ui.ZunePivot
import io.github.xerootg.zunelauncher.ui.ZuneScreen

private const val NoSearch = "none of your catalogues can be searched: add a music server in settings, under media sources"
private const val NothingFound = "nothing found"

/**
 * What every catalogue that can be searched found for [query]: a twist of albums, artists and
 * songs, each catalogue's results one after another under its name, with the words searched for
 * under the strip. An artist in the library opens their page; one that is not stays in its place,
 * greyed, saying so.
 */
@Composable
fun MarketSearchScreen(app: ZuneApp, query: String, open: (Screen, HeroOrigin?) -> Unit) {
    val providers = rememberProviders(app)
    val searchable = providers.filter { it.search != null }
    val actions = rememberMarketActions(app, open)
    Box(Modifier.fillMaxSize()) {
        MarketBackdrop(rememberBackdropPicture(providers))
        ZuneScreen("search", contentTop = 65f, contentRise = 0f) {
            HoldTiming {
                ZunePivot(listOf("albums", "artists", "songs"), stripMoves = StoreStripMoves, caption = query) { page ->
                    when (page) {
                        0 -> Albums(app, searchable, query, actions)
                        1 -> Artists(app, searchable, query, open)
                        else -> Songs(app, searchable, query, actions)
                    }
                }
            }
        }
    }
}

@Composable
private fun Albums(app: ZuneApp, providers: List<MarketProvider>, query: String, actions: MarketActions) {
    val shelf = rememberShelf(providers, query) { provider, page -> provider.search?.albums(query, page) }
    Listing {
        shelfParts(shelf, empty = NothingFound, none = NoSearch, retry = app.sources::retry) { part ->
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
    val shelf = rememberShelf(providers, query) { provider, page -> provider.search?.artists(query, page) }
    Listing {
        shelfParts(shelf, empty = NothingFound, none = NoSearch, retry = app.sources::retry) { part ->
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
    val shelf = rememberShelf(providers, query) { provider, page -> provider.search?.songs(query, page) }
    Listing {
        shelfParts(shelf, empty = NothingFound, none = NoSearch, retry = app.sources::retry) { part ->
            items(part.items) { song ->
                SongRow(
                    title = song.title,
                    detail = listOf(song.artist, song.album).filter { it.isNotBlank() }.joinToString(" · "),
                    onLongClick = { actions.songMenu(song) },
                    onClick = { actions.openSong(part.provider, song, null) },
                )
            }
        }
    }
}
