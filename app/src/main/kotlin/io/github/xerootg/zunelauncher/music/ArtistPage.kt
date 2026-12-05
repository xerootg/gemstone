package io.github.xerootg.zunelauncher.music

import io.github.xerootg.zunelauncher.ui.hangFrom
import io.github.xerootg.zunelauncher.ui.TypeText
import androidx.compose.foundation.lazy.rememberLazyListState
import io.github.xerootg.zunelauncher.ui.scrollBar
import io.github.xerootg.zunelauncher.ui.RowText
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.util.lerp
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.Artist
import io.github.xerootg.zunelauncher.media.ArtistInfo
import io.github.xerootg.zunelauncher.media.RelatedArtist
import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.motion.Accel
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.HoldTiming
import io.github.xerootg.zunelauncher.motion.LocalTransition
import io.github.xerootg.zunelauncher.motion.Phase
import io.github.xerootg.zunelauncher.motion.Settle
import io.github.xerootg.zunelauncher.motion.TransitionScope
import io.github.xerootg.zunelauncher.motion.rememberHold
import io.github.xerootg.zunelauncher.motion.zuneHold
import io.github.xerootg.zunelauncher.motion.zunePress
import io.github.xerootg.zunelauncher.sources.troubleLine
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.ZunePivot
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ZuneToolbar
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.tight
import io.github.xerootg.zunelauncher.ui.zuneUnits
import io.github.xerootg.zunelauncher.ui.onCanvas

private val Sections = listOf("albums", "songs", "about", "pictures", "related")

private const val KeepsNone = "needs a music server; add one in settings"
private const val CannotRead = "cannot read this from the server right now; tap to try again"

/** An answer that may be null, told apart from no answer yet. */
private class Answer(val info: ArtistInfo?)

/**
 * One artist as a twist page: their albums and songs, and what their source knows of them:
 * the biography, pictures, and artists like them. Their picture, where there is one, lies dim
 * behind the whole page. A source that keeps no such thing (the phone's own music) still shows
 * those sections, each with one greyed line saying how to get them. A read that failed says so
 * in one line, and tapping it asks again.
 *
 * The picture fades in late as the page arrives, under a scrim that comes early, so it never
 * shows undimmed; leaving, the two fade the other way about.
 */
@Composable
fun ArtistPage(app: ZuneApp, artist: Artist, open: (Screen, HeroOrigin?) -> Unit) {
    val actions = rememberMusicActions(app, open)
    val source = actions.source
    val albums = rememberMedia(source, artist.id) { albums(artist.id) }
    val tracks = rememberMedia(source, artist.id) { tracks(artist.id) }
    // Read again when the sources change, as the lists are: one may be removed or added while open.
    val revision by source.revision.collectAsState()
    val knows = remember(source, artist.id, revision) { source.knowsArtists(artist.id) }
    var attempt by remember { mutableIntStateOf(0) }
    val info = rememberMedia(source, artist.id, knows, attempt) { Answer(if (knows) artistInfo(artist.id) else null) }
    val troubles by app.library.troubles.collectAsState()
    val trouble = troubles.firstOrNull { it.source == artist.id.source }?.trouble
    val about = InfoState(knows, info, trouble) {
        app.sources.retry()
        attempt++
    }
    val transition = LocalTransition.current
    Box(Modifier.fillMaxSize()) {
        ArtistBackdrop(
            info?.info?.pictures?.firstOrNull(),
            pictureAlpha = { arrived(transition, Accel.Firm::transform) },
            scrimAlpha = { arrived(transition, Settle.Firm::transform) },
        )
        ZuneScreen(artist.name.lowercase(), contentTop = 65f) {
            HoldTiming {
                ZunePivot(Sections, caption = artist.name) { page ->
                    when (page) {
                        0 -> Listing {
                            toolbar(actions, artist)
                            albums?.let { albumRows(actions, it) }
                        }
                        1 -> Listing {
                            toolbar(actions, artist)
                            tracks?.let { songRows(actions, it) }
                        }
                        2 -> about.Show({ it.biography.isBlank() }, "the server has no biography for this artist") { Biography(artist.name, it.biography) }
                        3 -> about.Show({ it.pictures.isEmpty() }, "the server has no pictures of this artist") { Pictures(artist.name, it.pictures) }
                        else -> about.Show({ it.related.isEmpty() }, "the server knows no related artists") { Related(actions, it.related) }
                    }
                }
            }
        }
    }
}

/** How far the page has arrived, 0..1, through [curve]: running up as it arrives and down as it leaves. */
internal fun arrived(transition: TransitionScope, curve: (Float) -> Float): Float {
    val p = transition.progress()
    return when (transition.phase) {
        Phase.Idle -> 1f
        Phase.EnterForward, Phase.EnterBack -> curve(p)
        Phase.ExitForward, Phase.ExitBack -> curve(1f - p)
    }
}

private fun LazyListScope.toolbar(actions: MusicActions, artist: Artist) {
    // The heading over the list follows the toolbar directly.
    item { ZuneToolbar(playAndQueue(actions, artist.id), Modifier.padding(top = zuneUnits(16f)), gap = 0f) }
}

@Composable
private fun Listing(content: LazyListScope.() -> Unit) {
    val list = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().scrollBar(list), list, contentPadding = WindowInsets.navigationBars.asPaddingValues(), content = content)
}

/**
 * Whether the sections about the artist have anything to show: the source keeps nothing of the
 * kind, it is still being asked, or it could not answer; each of those is one line instead.
 */
private class InfoState(val knows: Boolean, val answer: Answer?, val trouble: SourceTrouble?, val retry: () -> Unit) {
    /** The section's [content], or the one line that stands in for it, [emptyLine] when [isEmpty]. */
    @Composable
    fun Show(isEmpty: (ArtistInfo) -> Boolean, emptyLine: String, content: @Composable (ArtistInfo) -> Unit) {
        val info = answer?.info
        val palette = LocalPalette.current
        when {
            !knows -> EmptyLine(KeepsNone, color = palette.text.copy(alpha = 0.4f))
            answer == null -> LoadingLine()
            info == null -> EmptyLine(trouble?.let(::troubleLine) ?: CannotRead, Modifier.zunePress(highlight = palette.text, onClick = retry))
            isEmpty(info) -> EmptyLine(emptyLine)
            else -> content(info)
        }
    }
}

/** The artist's name, very large over two lines at most, and the biography under it. */
@Composable
private fun Biography(name: String, biography: String) {
    val palette = LocalPalette.current
    Listing {
        item {
            TypeText(
                name,
                ZuneType.Huge.tight().copy(color = palette.text),
                Modifier.padding(horizontal = zuneUnits(8f)).hangFrom(48f, ZuneType.Huge),
                maxLines = 2,
            )
        }
        item {
            BasicText(
                biography,
                Modifier.padding(start = zuneUnits(8f), end = zuneUnits(8f), top = zuneUnits(16f), bottom = zuneUnits(16f)),
                style = ZuneType.Description.copy(color = palette.text).onCanvas(),
            )
        }
    }
}

/**
 * The artist's pictures two across, each under a light wash with the artist's name on it. The
 * tiles carry their own gap around the picture, so rows sit together as one grid.
 */
@Composable
private fun Pictures(name: String, pictures: List<String>) {
    val palette = LocalPalette.current
    Listing {
        item { Box(Modifier.height(zuneUnits(16f))) }
        items(pictures.chunked(2)) { pair ->
            Row {
                for (picture in pair) {
                    Box(Modifier.size(zuneUnits(136f), zuneUnits(100f)), contentAlignment = Alignment.Center) {
                        CroppedArt(picture, zuneUnits(132f), zuneUnits(96f))
                        Box(Modifier.size(zuneUnits(132f), zuneUnits(96f)).labelWash(palette.background, 0.3f, deepFrom = 0.7f))
                        RowText(
                            name,
                            ZuneType.Strong,
                            palette.text.copy(alpha = 0.7f),
                            Modifier.align(Alignment.BottomStart).padding(start = zuneUnits(8f), bottom = zuneUnits(6f)),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Artists like this one, each a full-width picture with their name over its lower half. One in
 * the owner's library opens their own page; one that is not stays in its place, greyed, saying so.
 */
@Composable
private fun Related(actions: MusicActions, related: List<RelatedArtist>) {
    Listing {
        item { Box(Modifier.height(zuneUnits(12f))) }
        items(related) { RelatedTile(actions, it) }
    }
}

/**
 * One related artist. Held, a thin frame and a highlight light over the picture, and the faint
 * box standing in for a missing picture brightens with them.
 */
@Composable
private fun RelatedTile(actions: MusicActions, related: RelatedArtist) {
    val palette = LocalPalette.current
    val hold = rememberHold()
    val artist = related.artist
    val name = rememberPlace()
    val tile = Modifier.fillMaxWidth().height(zuneUnits(128f))
    val photo = Modifier.size(zuneUnits(256f), zuneUnits(120f))
    Box(
        if (artist == null) {
            tile
        } else {
            tile.zuneHold(hold, { actions.menuFor(artist.name, artist.id) }, onClick = {
                actions.open(Screen.MusicArtist(artist), HeroOrigin(artist.id.encoded, name.rect))
            })
        }.padding(horizontal = zuneUnits(8f), vertical = zuneUnits(4f)).clipToBounds(),
    ) {
        // The stand-in lies under the picture, which covers it once loaded.
        Box(photo.drawBehind { drawRect(palette.text, alpha = 0.5f * lerp(0.4f, 1f, hold.level)) })
        CroppedArt(related.picture, zuneUnits(256f), zuneUnits(120f), placeholder = false)
        Box(photo.labelWash(palette.background, 0.4f, deepFrom = 0.55f))
        Box(
            photo.drawWithContent {
                val level = hold.level
                if (level > 0f) {
                    drawRect(palette.text, alpha = 0.16f * level)
                    // Inside the edge, since the tile clips anything past it.
                    val w = FrameUnits * size.width / 256f
                    drawRect(palette.text, Offset(w / 2f, w / 2f), Size(size.width - w, size.height - w), level, Stroke(w))
                }
            },
        )
        Column(Modifier.align(Alignment.BottomStart).padding(start = zuneUnits(8f), bottom = zuneUnits(6f))) {
            RowText(
                related.name,
                ZuneType.TileName,
                palette.text.copy(alpha = if (artist == null) 0.4f else 1f),
                Modifier.trackPlace(name),
                glow = hold::level,
            )
            if (artist == null) RowText("not in your library", ZuneType.Line, palette.text.copy(alpha = 0.6f))
        }
    }
}

// The frame a held tile shows, in units.
private const val FrameUnits = 1f

/**
 * A wash of the page's [colour] over a picture: [light] over the upper part, so the picture shows,
 * deepening from [deepFrom] down (a fraction of the height) to one strong enough that the label
 * written there keeps its contrast over any picture, even a white one.
 */
private fun Modifier.labelWash(colour: Color, light: Float, deepFrom: Float): Modifier = background(
    Brush.verticalGradient(
        0f to colour.copy(alpha = light),
        (deepFrom - 0.25f) to colour.copy(alpha = light),
        deepFrom to colour.copy(alpha = DeepWash),
        1f to colour.copy(alpha = DeepWash),
    ),
)

private const val DeepWash = 0.75f
