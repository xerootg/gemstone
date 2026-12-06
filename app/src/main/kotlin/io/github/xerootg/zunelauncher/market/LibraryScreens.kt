package io.github.xerootg.zunelauncher.market

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.ArtistNames
import io.github.xerootg.zunelauncher.offline.rememberOnPhone
import io.github.xerootg.zunelauncher.media.MarketProvider
import io.github.xerootg.zunelauncher.media.MarketSong
import io.github.xerootg.zunelauncher.media.ShelfPart
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.HoldTiming
import io.github.xerootg.zunelauncher.motion.ZuneMotion
import io.github.xerootg.zunelauncher.music.PictureRow
import io.github.xerootg.zunelauncher.music.rememberMedia
import io.github.xerootg.zunelauncher.music.rememberPlace
import io.github.xerootg.zunelauncher.settings.SettingPage
import io.github.xerootg.zunelauncher.ui.ToolbarAction
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ZuneToolbar
import io.github.xerootg.zunelauncher.ui.zuneUnits
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf

/** The shelves of the owner's library, by the name each row and page header shows. */
enum class LibraryShelf(val title: String) {
    Songs("liked songs"),
    Playlists("playlists"),
    Albums("albums"),
    Artists("artists"),
}

private const val NoLibrary = "sign in to a catalogue in settings to see your library here"

// YouTube Music is the only catalogue with a library, and its sign-in has a page of its own in
// settings rather than one under the media sources, so a lapsed one leads there.
private const val SignedOutHere = "not signed in: sign in again in settings, under youtube music"

@Composable
private fun rememberLibraryRecovery(app: ZuneApp, open: (Screen, HeroOrigin?) -> Unit): Recovery {
    val retry = rememberRecovery(app, open).retry
    return remember(retry, open) { Recovery(retry, { open(Screen.Setting(SettingPage.YtMusic), null) }, SignedOutHere) }
}

/**
 * The catalogues whose library can be shown now, following sign-ins, and a key that changes
 * whenever any of their sign-ins does, for shelves made for one account to be read again.
 */
internal class Libraries(val providers: List<MarketProvider>, val revision: List<Int>)

@Composable
internal fun rememberLibraries(providers: List<MarketProvider>): Libraries {
    val flow = remember(providers) {
        val withLibrary = providers.filter { it.library != null }
        if (withLibrary.isEmpty()) {
            flowOf(Libraries(emptyList(), emptyList()))
        } else {
            combine(withLibrary.map { provider -> combine(provider.library!!.offered, provider.library!!.revision) { on, revision -> Triple(provider, on, revision) } }) { all ->
                Libraries(all.filter { it.second }.map { it.first }, all.map { it.third })
            }
        }
    }
    val now = remember(providers) {
        Libraries(providers.filter { it.library?.offered?.value == true }, providers.mapNotNull { it.library?.revision?.value })
    }
    return flow.collectAsState(now).value
}

/** The library section of the music twist: a row for each shelf, its name growing into the shelf's page header. */
@Composable
internal fun LibraryRows(open: (Screen, HeroOrigin?) -> Unit) {
    Listing {
        for (shelf in LibraryShelf.entries) {
            item {
                val place = rememberPlace()
                NameRow(shelf.title, place) { open(Screen.MarketLibrary(shelf), HeroOrigin("market-library-${shelf.name}", place.rect)) }
            }
        }
    }
}

/**
 * One shelf of the owner's library, each signed-in catalogue's part under its name: liked songs
 * with a play button for all listed, as the top songs are; playlists and saved albums as album
 * rows that open their pages; followed artists by name, each opening the owner's own artist of
 * that name, greyed where the owner's library has none, as in search.
 */
@Composable
fun MarketLibraryScreen(app: ZuneApp, shelf: LibraryShelf, open: (Screen, HeroOrigin?) -> Unit) {
    val all = rememberProviders(app)
    val libraries = rememberLibraries(all)
    val mine = libraries.providers
    val actions = rememberMarketActions(app, open)
    val recovery = rememberLibraryRecovery(app, open)
    Box(Modifier.fillMaxSize()) {
        MarketBackdrop(rememberBackdropPicture(all))
        ZuneScreen(shelf.title) {
            HoldTiming {
                when (shelf) {
                    LibraryShelf.Songs -> {
                        val songs = rememberShelf("library-songs", mine, copy = libraries.revision) { provider, page -> provider.library?.likedSongs(page) }
                        val listed = songs.parts.orEmpty().flatMap(ShelfPart<MarketSong>::items)
                        val onPhone = app.offline.rememberOnPhone()
                        HoldTiming(ZuneMotion.SocialHoldMenu) {
                            Listing {
                                item {
                                    ZuneToolbar(
                                        listOf(ToolbarAction(ZuneIcon.Play, "play these songs", enabled = listed.any { it.track != null }) { actions.play(listed) }),
                                        Modifier.padding(top = zuneUnits(16f)),
                                        gap = 16f,
                                    )
                                }
                                shelfParts(songs, empty = "no liked songs", none = NoLibrary, recovery = recovery) { part ->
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
                    LibraryShelf.Playlists, LibraryShelf.Albums -> {
                        val albums = rememberShelf("library-${shelf.name}", mine, copy = libraries.revision) { provider, page ->
                            if (shelf == LibraryShelf.Playlists) provider.library?.savedPlaylists(page) else provider.library?.savedAlbums(page)
                        }
                        Listing {
                            shelfParts(albums, empty = if (shelf == LibraryShelf.Playlists) "no playlists" else "no saved albums", none = NoLibrary, recovery = recovery) { part ->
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
                    LibraryShelf.Artists -> {
                        val artists = rememberShelf("library-artists", mine, copy = libraries.revision) { provider, page -> provider.library?.followedArtists(page) }
                        // A catalogue that names no artist of the owner's is matched by name, as related artists are.
                        val owned = rememberMedia(app.library) { artists() }.orEmpty()
                        Listing {
                            shelfParts(artists, empty = "no followed artists", none = NoLibrary, recovery = recovery) { part ->
                                items(part.items) { found ->
                                    val place = rememberPlace()
                                    val artist = found.artist ?: owned.firstOrNull { ArtistNames.same(found.name, it.name) }
                                    NameRow(found.name, place, blocked = if (artist == null) "not in your library" else null) {
                                        artist?.let { open(Screen.MusicArtist(it), HeroOrigin(it.id.encoded, place.rect)) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
