package io.github.xerootg.zunelauncher.market

import androidx.compose.animation.core.Easing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.MarketAlbum
import io.github.xerootg.zunelauncher.media.MarketResult
import io.github.xerootg.zunelauncher.media.MarketSong
import io.github.xerootg.zunelauncher.motion.Away
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.Move
import io.github.xerootg.zunelauncher.motion.Moves
import io.github.xerootg.zunelauncher.motion.Settle
import io.github.xerootg.zunelauncher.motion.zuneMotion
import io.github.xerootg.zunelauncher.music.AlbumArt
import io.github.xerootg.zunelauncher.music.EmptyLine
import io.github.xerootg.zunelauncher.music.LoadingLine
import io.github.xerootg.zunelauncher.music.RowText
import io.github.xerootg.zunelauncher.music.rememberPlace
import io.github.xerootg.zunelauncher.music.trackPlace
import io.github.xerootg.zunelauncher.ui.HeaderPicture
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.PageHeader
import io.github.xerootg.zunelauncher.ui.ToolbarAction
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZuneText
import io.github.xerootg.zunelauncher.ui.ZuneToolbar
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.tight
import io.github.xerootg.zunelauncher.ui.zuneUnits

/**
 * An item page's title: in from behind as the page arrives, still while the page goes deeper,
 * dropping away on the way back, and simply there once a return is over. [easing] is how it
 * settles, coming and going.
 */
private fun titleMoves(easing: Easing) = Moves(
    enterForward = Move(Away(z = 300f), easing),
    enterBack = Move.AtEnd,
    exitBack = Move(Away(z = 200f), easing),
)

private val AlbumTitleMoves = titleMoves(Settle.Standard)

/** The song page settles more softly throughout than the album page. */
private val SongTitleMoves = titleMoves(Settle.Soft)
private val SongAreaMoves = Moves(
    enterForward = Move(Away(z = 300f), Settle.Soft),
    exitForward = Move(Away(z = -300f), Settle.Soft),
    enterBack = Move(Away(z = -200f), Settle.Soft),
    exitBack = Move(Away(z = 200f), Settle.Soft),
)

/** Where an item page's scrolling area starts, in units down the screen. */
private const val AreaTop = 116f

/** Where the album page's title and artist line start, at the usual type size. */
private const val AlbumTitleTop = 70f
private const val AlbumArtistTop = 92f

/** Why a page about something from a catalogue that has since gone shows nothing. */
private const val Gone = "this catalogue is no longer set up"

/**
 * One album from a catalogue, or a playlist, which catalogues list as albums: its cover behind
 * the header, its title and artist (who made a playlist), play and queue, the catalogue it is
 * from, and its songs, listed to read rather than to tap. The header keeps
 * the title it was opened with, so the word that grew into it does not change under it.
 */
@Composable
fun MarketAlbumPage(app: ZuneApp, providerId: String, opened: MarketAlbum, open: (Screen, HeroOrigin?) -> Unit) {
    val provider = rememberProvider(app, providerId)
    val actions = rememberMarketActions(app, open)
    val recovery = rememberRecovery(app, open)
    val ready = rememberSourcesReady(app)
    var attempt by remember { mutableIntStateOf(0) }
    val answer = rememberAnswer(provider, opened.key, attempt) { provider?.details?.album(opened.key) }
    // What the page was opened with shows at once; the catalogue's fuller answer replaces it.
    val album = (answer as? MarketResult.Found)?.value?.album ?: opened
    val songs = (answer as? MarketResult.Found)?.value?.songs
    val playable = songs.orEmpty().any { it.track != null }
    Box(Modifier.fillMaxSize()) {
        // With no picture tapped, the cover grows in from the screen's left edge.
        HeaderPicture(startLeft = 0f) { AlbumArt(album.artwork, zuneUnits(295f), placeholder = false) }
        PageHeader(opened.title.lowercase())
        // Title, artist line and list follow one another, so larger system type pushes the list
        // down instead of drawing over it; at the usual size they sit at 70, 92 and 116.
        Column(Modifier.fillMaxSize().padding(top = zuneUnits(AlbumTitleTop))) {
            Column(Modifier.heightIn(min = zuneUnits(AreaTop - AlbumTitleTop))) {
                ZuneText(
                    album.title,
                    ZuneType.Title.tight(),
                    Modifier.heightIn(min = zuneUnits(AlbumArtistTop - AlbumTitleTop))
                        .padding(start = zuneUnits(8f), end = zuneUnits(8f)).zuneMotion(AlbumTitleMoves),
                )
                ZuneText(
                    listOfNotNull(album.artist.ifBlank { null }, album.year?.toString()).joinToString(" · "),
                    ZuneType.Second.tight(),
                    Modifier.padding(start = zuneUnits(8f), end = zuneUnits(8f)).zuneMotion(Moves.Content),
                    color = LocalPalette.current.text.copy(alpha = 0.6f),
                )
            }
            Area(0f, Moves.Content) {
                item {
                    ZuneToolbar(
                        listOf(
                            ToolbarAction(ZuneIcon.Play, "play the album", enabled = playable) { actions.play(songs.orEmpty()) },
                            ToolbarAction(ZuneIcon.Add, "add the album to the queue", enabled = playable) { actions.queue(songs.orEmpty()) },
                        ),
                        gap = 24f,
                    )
                }
                item { From(provider?.name) }
                when {
                    provider == null -> item { if (ready) EmptyLine(Gone) else LoadingLine() }
                    answer == null -> item { LoadingLine() }
                    answer is MarketResult.Refused -> item { TroubleLine(answer.trouble, { recovery.retry(); attempt++ }, recovery.signIn) }
                    songs.isNullOrEmpty() -> item { EmptyLine("no songs listed here") }
                    else -> {
                        item { Box(Modifier.height(zuneUnits(20f))) }
                        items(songs) { song -> AlbumSong(song.title) }
                    }
                }
            }
        }
    }
}

/**
 * One song from a catalogue: its name under the header, play and queue, its artist (whose page
 * opens, when they are in the library), its album, and the catalogue it is from. What the page was
 * opened with shows at once; the catalogue's fuller answer replaces it when it comes. A name too
 * long for one line takes two, and the area under it starts lower where two lines of the
 * system's type need more room than the usual place leaves.
 */
@Composable
fun MarketSongPage(app: ZuneApp, providerId: String, opened: MarketSong, open: (Screen, HeroOrigin?) -> Unit) {
    val provider = rememberProvider(app, providerId)
    val actions = rememberMarketActions(app, open)
    val recovery = rememberRecovery(app, open)
    val ready = rememberSourcesReady(app)
    var attempt by remember { mutableIntStateOf(0) }
    val answer = rememberAnswer(provider, opened.key, attempt) { provider?.details?.song(opened.key) }
    val song = (answer as? MarketResult.Found)?.value ?: opened
    val palette = LocalPalette.current
    val artist = rememberPlace()
    val titleStyle = ZuneType.Big.tight()
    val titleUnits = with(LocalDensity.current) { (titleStyle.lineHeight * 2).toDp() } / zuneUnits(1f)
    Box(Modifier.fillMaxSize()) {
        PageHeader(opened.title.lowercase())
        ZuneText(
            song.title,
            titleStyle,
            Modifier.padding(start = zuneUnits(8f), end = zuneUnits(8f), top = zuneUnits(SongTitleTop)).zuneMotion(SongTitleMoves),
            maxLines = 2,
        )
        Area(maxOf(AreaTop, SongTitleTop + titleUnits), SongAreaMoves) {
            item {
                val one = listOf(song)
                ZuneToolbar(
                    listOf(
                        ToolbarAction(ZuneIcon.Play, "play the song", enabled = song.track != null) { actions.play(one) },
                        ToolbarAction(ZuneIcon.Add, "add the song to the queue", enabled = song.track != null) { actions.queue(one) },
                    ),
                )
            }
            item {
                val link = song.artistLink
                // The tap is taken across the row and at least a finger tall, not only on the name.
                PressText(
                    song.artist,
                    ZuneType.StoreArtist,
                    palette.text,
                    Modifier.padding(start = zuneUnits(8f), top = zuneUnits(3f)).trackPlace(artist),
                    touch = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    onClick = link?.let { { open(Screen.MusicArtist(it), HeroOrigin(it.id.encoded, artist.rect)) } },
                )
            }
            item { RowText(song.album, ZuneType.Second.copy(fontWeight = FontWeight.SemiBold), palette.text.copy(alpha = 0.6f), Modifier.padding(start = zuneUnits(8f))) }
            item { From(provider?.name, top = 16f) }
            when {
                provider == null -> item { if (ready) EmptyLine(Gone) else LoadingLine() }
                answer == null -> item { LoadingLine() }
                answer is MarketResult.Refused && song.track == null -> item {
                    TroubleLine(answer.trouble, { recovery.retry(); attempt++ }, recovery.signIn)
                }
            }
        }
    }
}

/** Where the song page's name starts, in units down the screen. */
private const val SongTitleTop = 64f

/** The scrolling part of an item page, from [top] units down, moving in depth as one block. */
@Composable
private fun Area(top: Float, moves: Moves, content: LazyListScope.() -> Unit) {
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        Modifier.fillMaxSize().padding(top = zuneUnits(top)).zuneMotion(moves),
        contentPadding = PaddingValues(top = zuneUnits(16f), bottom = bottom),
        content = content,
    )
}

/** The status line under the toolbar: which catalogue this is from. */
@Composable
private fun From(name: String?, top: Float = 0f) {
    if (name == null) return
    RowText("from $name", ZuneType.Status, LocalPalette.current.text.copy(alpha = 0.5f), Modifier.padding(start = zuneUnits(8f), top = zuneUnits(top)))
}

/** One of an album's songs, by name, 64 units tall. */
@Composable
private fun AlbumSong(title: String) {
    Box(Modifier.fillMaxWidth().height(zuneUnits(64f)).clipToBounds(), contentAlignment = Alignment.CenterStart) {
        RowText(title, ZuneType.AlbumSong, LocalPalette.current.text, Modifier.padding(start = zuneUnits(8f)))
    }
}
