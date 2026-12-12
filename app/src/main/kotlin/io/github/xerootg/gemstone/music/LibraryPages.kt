package io.github.xerootg.gemstone.music

import io.github.xerootg.gemstone.ui.LoadingLook
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.media.Album
import io.github.xerootg.gemstone.media.Genre
import io.github.xerootg.gemstone.media.MediaId
import io.github.xerootg.gemstone.media.Track
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.motion.HoldTiming
import io.github.xerootg.gemstone.offline.KeptGroup
import io.github.xerootg.gemstone.offline.keepButton
import io.github.xerootg.gemstone.offline.rememberOnPhone
import io.github.xerootg.gemstone.ui.ToolbarAction
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemItemPage
import io.github.xerootg.gemstone.ui.GemToolbar
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.Heading
import io.github.xerootg.gemstone.ui.HeadingBelow
import io.github.xerootg.gemstone.ui.HeadingGap
import io.github.xerootg.gemstone.ui.SongHeadingRoom
import androidx.compose.ui.unit.sp

/** Play everything in [within], or add it all to the queue. */
internal fun playAndQueue(actions: MusicActions, within: MediaId) = listOf(
    ToolbarAction(GemIcon.Play, "play all") { actions.playAll(within) },
    ToolbarAction(GemIcon.Add, "add all to the queue") { actions.queueAll(within) },
)

/** What keeping [album] whole is filed as. */
internal fun keptAlbum(album: Album) = KeptGroup(album.id.encoded, album.title, album.artist, album.artwork)

/** One album: its cover behind the header, play, queue and keep, and its songs in album order. */
@Composable
fun AlbumPage(app: GemApp, album: Album, open: (Screen, HeroOrigin?) -> Unit) {
    val actions = rememberMusicActions(app, open)
    val tracks = rememberMedia(actions.source, album.id) { tracks(album.id) }
    val onPhone = app.offline.rememberOnPhone()
    val keep = app.offline.keepButton(keptAlbum(album), tracks.orEmpty())
    HoldTiming {
        GemItemPage(
            header = album.title.lowercase(),
            title = album.title,
            subtitle = listOfNotNull(album.artist, album.year?.toString()).joinToString(" · "),
            picture = { AlbumArt(album.artwork, gemUnits(295f), placeholder = false) },
            loading = tracks == null,
        ) {
            // The songs follow the toolbar directly.
            item { GemToolbar(playAndQueue(actions, album.id) + keep, gap = 0f) }
            val songs = tracks ?: return@GemItemPage
            itemsIndexed(songs, key = { _, it -> it.id.encoded }) { index, track ->
                SongRow(
                    title = track.title,
                    detail = null,
                    style = GemType.AlbumSong,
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
fun GenrePage(app: GemApp, genre: Genre, open: (Screen, HeroOrigin?) -> Unit) {
    val actions = rememberMusicActions(app, open)
    val albums = rememberMedia(actions.source, genre.id) { albums(genre.id) }
    HoldTiming {
        GemItemPage(
            header = genre.name.lowercase(),
            title = genre.name,
            // An empty line until the albums are counted, so the list does not jump down.
            subtitle = albums?.let { countOf(it.size, "album", "albums") } ?: "",
            titleStyle = GenreTitle,
            // Faint covers stand where the first albums will be until they arrive.
            loading = albums == null,
            placeholder = LoadingLook.Covers,
        ) {
            item { GemToolbar(playAndQueue(actions, genre.id), gap = 0f) }
            albums?.let { albumRows(actions, it, heading = false) }
        }
    }
}

/** A genre's title, set a size smaller than an album's. */
private val GenreTitle = GemType.Title.copy(fontSize = 32.sp)

/** The height of the heading over a list of albums, which a list still loading keeps free. */
internal const val AlbumHeadingRoom = HeadingGap + HeadingBelow

internal fun LazyListScope.albumRows(actions: MusicActions, albums: List<Album>, heading: Boolean = true) {
    if (heading) item { Heading(countOf(albums.size, "album", "albums"), room = AlbumHeadingRoom) }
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
    item { Heading(countOf(tracks.size, "song", "songs"), room = SongHeadingRoom) }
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
