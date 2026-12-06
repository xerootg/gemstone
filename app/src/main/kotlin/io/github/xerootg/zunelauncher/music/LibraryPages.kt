package io.github.xerootg.zunelauncher.music

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.Album
import io.github.xerootg.zunelauncher.media.Genre
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.Track
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.HoldTiming
import io.github.xerootg.zunelauncher.offline.KeptGroup
import io.github.xerootg.zunelauncher.offline.keepButton
import io.github.xerootg.zunelauncher.offline.rememberOnPhone
import io.github.xerootg.zunelauncher.ui.ToolbarAction
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZuneItemPage
import io.github.xerootg.zunelauncher.ui.ZuneToolbar
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.zuneUnits
import androidx.compose.ui.unit.sp

/** Play everything in [within], or add it all to the queue. */
internal fun playAndQueue(actions: MusicActions, within: MediaId) = listOf(
    ToolbarAction(ZuneIcon.Play, "play all") { actions.playAll(within) },
    ToolbarAction(ZuneIcon.Add, "add all to the queue") { actions.queueAll(within) },
)

/** What keeping [album] whole is filed as. */
internal fun keptAlbum(album: Album) = KeptGroup(album.id.encoded, album.title, album.artist, album.artwork)

/** One album: its cover behind the header, play, queue and keep, and its songs in album order. */
@Composable
fun AlbumPage(app: ZuneApp, album: Album, open: (Screen, HeroOrigin?) -> Unit) {
    val actions = rememberMusicActions(app, open)
    val tracks = rememberMedia(actions.source, album.id) { tracks(album.id) }
    val onPhone = app.offline.rememberOnPhone()
    val keep = app.offline.keepButton(keptAlbum(album), tracks.orEmpty())
    HoldTiming {
        ZuneItemPage(
            header = album.title.lowercase(),
            title = album.title,
            subtitle = listOfNotNull(album.artist, album.year?.toString()).joinToString(" · "),
            picture = { AlbumArt(album.artwork, zuneUnits(295f), placeholder = false) },
        ) {
            // The songs follow the toolbar directly.
            item { ZuneToolbar(playAndQueue(actions, album.id) + keep, gap = 0f) }
            val songs = tracks ?: return@ZuneItemPage
            itemsIndexed(songs, key = { _, it -> it.id.encoded }) { index, track ->
                SongRow(
                    title = track.title,
                    detail = null,
                    style = ZuneType.AlbumSong,
                    onPhone = onPhone(track.id),
                    onLongClick = { actions.songMenu(track) },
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
    val albums = rememberMedia(actions.source, genre.id) { albums(genre.id) }
    HoldTiming {
        ZuneItemPage(
            header = genre.name.lowercase(),
            title = genre.name,
            // An empty line until the albums are counted, so the list does not jump down.
            subtitle = albums?.let { countOf(it.size, "album", "albums") } ?: "",
            titleStyle = GenreTitle,
        ) {
            item { ZuneToolbar(playAndQueue(actions, genre.id), gap = 0f) }
            albums?.let { albumRows(actions, it, heading = false) }
        }
    }
}

/** A genre's title, set a size smaller than an album's. */
private val GenreTitle = ZuneType.Title.copy(fontSize = 32.sp)

internal fun LazyListScope.albumRows(actions: MusicActions, albums: List<Album>, heading: Boolean = true) {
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
            onLongClick = { actions.menuFor(album.title, album.id, keptAlbum(album)) },
            onClick = { actions.open(Screen.MusicAlbum(album), HeroOrigin(album.id.encoded, name.rect, cover.rect)) },
        )
    }
}

internal fun LazyListScope.songRows(actions: MusicActions, tracks: List<Track>, onPhone: (MediaId) -> Boolean) {
    item { ListHeading(countOf(tracks.size, "song", "songs"), room = SongHeadingRoom) }
    itemsIndexed(tracks, key = { _, it -> it.id.encoded }) { index, track ->
        SongRow(
            title = track.title,
            detail = track.album,
            onPhone = onPhone(track.id),
            onLongClick = { actions.songMenu(track) },
            onClick = { actions.play(tracks, index) },
        )
    }
}
