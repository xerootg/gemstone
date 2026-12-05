package io.github.xerootg.zunelauncher.music

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.Album
import io.github.xerootg.zunelauncher.media.Artist
import io.github.xerootg.zunelauncher.media.Genre
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.Track
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.HoldTiming
import io.github.xerootg.zunelauncher.ui.ToolbarAction
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZuneItemPage
import io.github.xerootg.zunelauncher.ui.ZunePivot
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ZuneToolbar
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.zuneUnits

/** Play everything in [within], or add it all to the queue. */
private fun playAndQueue(actions: MusicActions, within: MediaId) = listOf(
    ToolbarAction(ZuneIcon.Play, "play all") { actions.playAll(within) },
    ToolbarAction(ZuneIcon.Add, "add all to the queue") { actions.queueAll(within) },
)

/** One artist as a twist page: their albums, and all their songs. */
@Composable
fun ArtistPage(app: ZuneApp, artist: Artist, open: (Screen, HeroOrigin?) -> Unit) {
    val actions = rememberMusicActions(app, open)
    val albums = rememberMedia(actions.source, artist.id) { albums(artist.id) }
    val tracks = rememberMedia(actions.source, artist.id) { tracks(artist.id) }
    ZuneScreen(artist.name.lowercase(), contentTop = 65f) {
        HoldTiming {
            ZunePivot(listOf("albums", "songs")) { page ->
                LazyColumn(Modifier.fillMaxSize(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
                    item { ZuneToolbar(playAndQueue(actions, artist.id), Modifier.padding(top = zuneUnits(16f))) }
                    if (page == 0) {
                        albums?.let { albumRows(actions, it) }
                    } else {
                        tracks?.let { songRows(actions, it) }
                    }
                }
            }
        }
    }
}

/** One album: its cover behind the header, and its songs in album order. */
@Composable
fun AlbumPage(app: ZuneApp, album: Album, open: (Screen, HeroOrigin?) -> Unit) {
    val actions = rememberMusicActions(app, open)
    val tracks = rememberMedia(actions.source, album.id) { tracks(album.id) }
    HoldTiming {
        ZuneItemPage(
            header = album.title.lowercase(),
            title = album.title,
            subtitle = listOfNotNull(album.artist, album.year?.toString()).joinToString(" · "),
            picture = { AlbumArt(album.artwork, zuneUnits(295f), placeholder = false) },
        ) {
            item { ZuneToolbar(playAndQueue(actions, album.id)) }
            val songs = tracks ?: return@ZuneItemPage
            itemsIndexed(songs, key = { _, it -> it.id.encoded }) { index, track ->
                SongRow(
                    title = track.title,
                    detail = null,
                    style = ZuneType.AlbumSong,
                    onLongClick = { actions.menu(track.title, listOf(track)) },
                    onClick = { actions.play(songs, index) },
                )
            }
        }
    }
}

/** One genre: the albums that have songs in it. */
@Composable
fun GenrePage(app: ZuneApp, genre: Genre, open: (Screen, HeroOrigin?) -> Unit) {
    val actions = rememberMusicActions(app, open)
    val albums = rememberMedia(actions.source, genre.id) { albumsHolding(albums(), tracks(genre.id)) }
    HoldTiming {
        ZuneItemPage(
            header = genre.name.lowercase(),
            title = genre.name,
            // An empty line until the albums are counted, so the list does not jump down.
            subtitle = albums?.let { countOf(it.size, "album", "albums") } ?: "",
        ) {
            item { ZuneToolbar(playAndQueue(actions, genre.id)) }
            albums?.let { albumRows(actions, it, heading = false) }
        }
    }
}

private fun LazyListScope.albumRows(actions: MusicActions, albums: List<Album>, heading: Boolean = true) {
    if (heading) item { ListHeading(countOf(albums.size, "album", "albums")) }
    items(albums, key = { it.id.encoded }) { album ->
        val songs = rememberMedia(actions.source, album.id) { tracks(album.id).map(Track::title) }.orEmpty()
        val name = rememberPlace()
        val cover = rememberPlace()
        AlbumRow(
            album = album,
            songs = songs,
            name = name,
            cover = cover,
            onPlay = { actions.playAll(album.id) },
            onLongClick = { actions.menuFor(album.title, album.id) },
            onClick = { actions.open(Screen.MusicAlbum(album), HeroOrigin(album.id.encoded, name.rect, cover.rect)) },
        )
    }
}

private fun LazyListScope.songRows(actions: MusicActions, tracks: List<Track>) {
    item { ListHeading(countOf(tracks.size, "song", "songs")) }
    itemsIndexed(tracks, key = { _, it -> it.id.encoded }) { index, track ->
        SongRow(
            title = track.title,
            detail = track.album,
            onLongClick = { actions.menu(track.title, listOf(track)) },
            onClick = { actions.play(tracks, index) },
        )
    }
}
