package io.github.xerootg.zunelauncher.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.Album
import io.github.xerootg.zunelauncher.media.Artist
import io.github.xerootg.zunelauncher.media.Genre
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.HoldTiming
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.ui.AlphabetScrubber
import io.github.xerootg.zunelauncher.ui.LetterRow
import io.github.xerootg.zunelauncher.ui.LetterTile
import io.github.xerootg.zunelauncher.ui.Lettered
import io.github.xerootg.zunelauncher.ui.LetteredList
import io.github.xerootg.zunelauncher.ui.ScrubberWidth
import io.github.xerootg.zunelauncher.ui.ZunePivot
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.lettered
import io.github.xerootg.zunelauncher.ui.zuneUnits

private const val NoMusic = "no music on this phone yet"

/** The music library: artists, albums, songs and genres as a twist page. */
@Composable
fun MusicScreen(app: ZuneApp, requestAccess: () -> Unit, open: (Screen, HeroOrigin?) -> Unit) {
    val access by app.localMedia.access.collectAsState()
    val actions = rememberMusicActions(app, open)
    ZuneScreen("music", contentTop = 65f) {
        if (!access.audio) {
            ZuneRow(
                title = "allow music access",
                detail = "needed to list the music on this phone",
                modifier = Modifier.zuneItem(0),
                onClick = requestAccess,
            )
            return@ZuneScreen
        }
        HoldTiming {
            ZunePivot(listOf("artists", "albums", "songs", "genres")) { page ->
                when (page) {
                    0 -> Artists(actions)
                    1 -> Albums(actions)
                    2 -> Songs(actions)
                    else -> Genres(actions)
                }
            }
        }
    }
}

@Composable
private fun Artists(actions: MusicActions) {
    val list = rememberMedia(actions.source) { lettered(artists(), Artist::name) { it.id.encoded } } ?: return
    if (list.ordered.isEmpty()) return EmptyLine(NoMusic)
    LetteredList(list) { artist, slot ->
        val covers = rememberMedia(actions.source, artist.id) { albums(artist.id).map(Album::artwork) }.orEmpty()
        val name = rememberPlace()
        ArtistRow(
            title = artist.name,
            covers = covers,
            name = name,
            modifier = slot,
            onPlay = { actions.playAll(artist.id) },
            onLongClick = { actions.menuFor(artist.name, artist.id) },
            onClick = { actions.open(Screen.MusicArtist(artist), HeroOrigin(artist.id.encoded, name.rect)) },
        )
    }
}

@Composable
private fun Songs(actions: MusicActions) {
    val list = rememberMedia(actions.source) { lettered(tracks(), { it.title }) { it.id.encoded } } ?: return
    if (list.ordered.isEmpty()) return EmptyLine(NoMusic)
    LetteredList(list) { track, slot ->
        SongRow(
            title = track.title,
            detail = track.artist,
            modifier = slot,
            onLongClick = { actions.menu(track.title, listOf(track)) },
            onClick = { actions.play(list.ordered, list.ordered.indexOf(track)) },
        )
    }
}

@Composable
private fun Genres(actions: MusicActions) {
    // Whether there is any music at all, so an empty library reads the same here as on the
    // other pages and the genre line is kept for music that is only missing its tags.
    val (list, anyMusic) = rememberMedia(actions.source) {
        val genres = genres()
        lettered(genres, Genre::name) { it.id.encoded } to (genres.isNotEmpty() || tracks().isNotEmpty())
    } ?: return
    if (list.ordered.isEmpty()) return EmptyLine(if (anyMusic) "none of your music is tagged with a genre" else NoMusic)
    LetteredList(list) { genre, slot ->
        val covers = rememberMedia(actions.source, genre.id) { coversOf(tracks(genre.id)) }.orEmpty()
        val name = rememberPlace()
        ArtistRow(
            title = genre.name,
            covers = covers,
            name = name,
            modifier = slot,
            onPlay = { actions.playAll(genre.id) },
            onLongClick = { actions.menuFor(genre.name, genre.id) },
            onClick = { actions.open(Screen.MusicGenre(genre), HeroOrigin(genre.id.encoded, name.rect)) },
        )
    }
}

@Composable
private fun Albums(actions: MusicActions) {
    val list = rememberMedia(actions.source) { lettered(albums(), Album::title) { it.id.encoded } } ?: return
    if (list.ordered.isEmpty()) return EmptyLine(NoMusic)
    AlbumGrid(list, actions)
}

/**
 * Albums three across, with letter tiles across the full width between the groups. Opening
 * one grows its cover into the album page's header picture.
 */
@Composable
private fun AlbumGrid(list: Lettered<Album>, actions: MusicActions) {
    val state = rememberLazyGridState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tile = (maxWidth - ScrubberWidth) / 3
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            state = state,
            modifier = Modifier.fillMaxSize().padding(end = ScrubberWidth),
            contentPadding = WindowInsets.navigationBars.asPaddingValues(),
        ) {
            itemsIndexed(
                list.rows,
                key = { _, row -> row.key },
                span = { _, row -> GridItemSpan(if (row is LetterRow.Header) maxLineSpan else 1) },
            ) { index, row ->
                val slot = Modifier.zuneItem { (index - state.firstVisibleItemIndex) / 3 + 1 }
                when (row) {
                    is LetterRow.Header -> Box {
                        LetterTile(row.letter, slot.padding(start = zuneUnits(8f), top = 14.dp, bottom = 6.dp))
                    }
                    is LetterRow.Item -> {
                        val album = row.item
                        val cover = rememberPlace()
                        AlbumTile(
                            album = album,
                            tile = tile,
                            cover = cover,
                            modifier = slot,
                            onLongClick = { actions.menuFor(album.title, album.id) },
                            onClick = { actions.open(Screen.MusicAlbum(album), HeroOrigin(album.id.encoded, null, cover.rect)) },
                        )
                    }
                }
            }
        }
        AlphabetScrubber(list.letters, Modifier.align(Alignment.CenterEnd).navigationBarsPadding()) { letter ->
            val target = list.rowOf(letter)
            if (target >= 0) state.requestScrollToItem(target)
        }
    }
}
