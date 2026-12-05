package io.github.xerootg.zunelauncher.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.util.lerp
import io.github.xerootg.zunelauncher.media.Album
import io.github.xerootg.zunelauncher.motion.HoldState
import io.github.xerootg.zunelauncher.motion.rememberHold
import io.github.xerootg.zunelauncher.motion.zuneHold
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.RoundButton
import io.github.xerootg.zunelauncher.ui.RoundSpec
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.rootRect
import io.github.xerootg.zunelauncher.ui.zuneUnits

/** Remembers where something was last laid out, for a hero to fly from; not state, so it never recomposes. */
class Place {
    var rect: Rect? = null
}

fun Modifier.trackPlace(place: Place): Modifier = onGloballyPositioned { place.rect = it.rootRect() }

/**
 * One line of row text. Names are not cut short with an ellipsis: they run on to the edge of
 * the list and are clipped there. A held row's name glows by [glow], 0..1.
 *
 * The glow is a second, blurred copy laid over the text and faded in while drawing, so a row
 * whose glow animates is not composed and laid out again every frame. The copy exists only
 * while the glow is above zero.
 */
@Composable
fun RowText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    glow: (() -> Float)? = null,
) {
    val plain = style.copy(color = color)
    if (glow == null) return LineOfText(text, plain, modifier, maxLines)
    val lit by remember(glow) { derivedStateOf { glow() > 0f } }
    Box(modifier) {
        LineOfText(text, plain, Modifier, maxLines)
        if (lit) {
            LineOfText(
                text,
                plain.copy(shadow = Shadow(color.copy(alpha = 0.8f), blurRadius = 24f)),
                Modifier.graphicsLayer { alpha = glow() },
                maxLines,
            )
        }
    }
}

@Composable
private fun LineOfText(text: String, style: TextStyle, modifier: Modifier, maxLines: Int) {
    BasicText(text, modifier, style, maxLines = maxLines, softWrap = maxLines > 1, overflow = TextOverflow.Clip)
}

/** A row's second lines: faint at rest, full while the row is held. Applied while drawing. */
fun Modifier.brightenWith(hold: HoldState): Modifier = graphicsLayer { alpha = lerp(0.6f, 1f, hold.level) }

/**
 * A song, or anything else listed the same way: its name and a detail line, 64 units tall. In
 * the song list of now playing the position in the queue stands at the left and [highlight]
 * marks the current song. A row with nothing to offer on a hold passes no [onLongClick].
 */
@Composable
fun SongRow(
    title: String,
    detail: String?,
    modifier: Modifier = Modifier,
    number: String? = null,
    highlight: Boolean = false,
    style: TextStyle = ZuneType.Song,
    onLongClick: (() -> Unit)?,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val hold = rememberHold()
    val left = if (number != null) 52f else 8f
    Box(modifier.fillMaxWidth().height(zuneUnits(64f)).zuneHold(hold, onLongClick, onClick).clipToBounds()) {
        if (number != null) {
            BasicText(
                number,
                Modifier.width(zuneUnits(42f)).padding(top = zuneUnits(12f)),
                style = ZuneType.Detail.copy(color = palette.text.copy(alpha = 0.6f), textAlign = TextAlign.End),
                maxLines = 1,
            )
        }
        val vertical = if (detail == null) Modifier.align(Alignment.CenterStart) else Modifier.padding(top = zuneUnits(8f))
        RowText(
            title,
            style,
            if (highlight) palette.accent else palette.text,
            vertical.padding(start = zuneUnits(left)),
            glow = hold::level,
        )
        if (detail != null) {
            RowText(
                detail,
                ZuneType.Detail,
                palette.text,
                Modifier.padding(start = zuneUnits(left + 1f), top = zuneUnits(33f)).brightenWith(hold),
            )
        }
    }
}

/**
 * An artist or a genre: a round play button at the left, the name in bold, and under it a
 * strip of tiny covers of its albums, followed by [label], the name of its source, when the
 * owner needs to tell sources apart. [name] records where the name sits, for the page header
 * to grow out of.
 */
@Composable
fun ArtistRow(
    title: String,
    covers: List<String?>,
    name: Place,
    modifier: Modifier = Modifier,
    label: String? = null,
    onPlay: () -> Unit,
    onLongClick: () -> Unit,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val hold = rememberHold()
    Box(modifier.fillMaxWidth().height(zuneUnits(64f)).zuneHold(hold, onLongClick, onClick)) {
        RoundButton(
            ZuneIcon.Play,
            RoundSpec.Row,
            Modifier.align(Alignment.CenterStart),
            glowDelay = 8,
            description = "play $title",
            onClick = onPlay,
        )
        RowText(
            title,
            ZuneType.Name,
            palette.text,
            Modifier.padding(start = zuneUnits(52f), top = zuneUnits(10f)).trackPlace(name),
            glow = hold::level,
        )
        Row(
            Modifier.padding(start = zuneUnits(53f), top = zuneUnits(34f)).graphicsLayer { alpha = 0.6f },
            horizontalArrangement = Arrangement.spacedBy(zuneUnits(4f)),
        ) {
            for (cover in covers.take(10)) AlbumArt(cover, zuneUnits(16f))
            if (label != null) RowText(label, ZuneType.Detail, palette.text, Modifier.align(Alignment.CenterVertically))
        }
    }
}

/**
 * An album in a list: the cover at the left with a small play button in its corner, the name
 * in bold, the artist, and the album's song names in tiny type as a texture underneath.
 */
@Composable
fun AlbumRow(
    album: Album,
    songs: List<String>,
    name: Place,
    cover: Place,
    modifier: Modifier = Modifier,
    onPlay: () -> Unit,
    onLongClick: () -> Unit,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val hold = rememberHold()
    Row(modifier.fillMaxWidth().height(zuneUnits(132f)).zuneHold(hold, onLongClick, onClick)) {
        Box(Modifier.padding(top = zuneUnits(2f)).trackPlace(cover)) {
            AlbumArt(album.artwork, zuneUnits(128f)) {
                RowText(
                    album.title,
                    ZuneType.BigLight,
                    palette.text,
                    Modifier.align(Alignment.BottomStart).padding(zuneUnits(6f)),
                    maxLines = 2,
                )
            }
            RoundButton(ZuneIcon.Play, RoundSpec.Corner, Modifier.align(Alignment.TopEnd), description = "play ${album.title}", onClick = onPlay)
        }
        Column(Modifier.padding(start = zuneUnits(8f), top = zuneUnits(2f))) {
            RowText(
                album.title,
                ZuneType.NameTight,
                palette.text,
                Modifier.heightIn(max = zuneUnits(35f)).clipToBounds().trackPlace(name),
                maxLines = 2,
                glow = hold::level,
            )
            RowText(album.artist, ZuneType.Line, palette.text, Modifier.brightenWith(hold))
            BasicText(
                songs.joinToString("  "),
                Modifier.padding(start = zuneUnits(8f), top = zuneUnits(4f)).size(zuneUnits(120f), zuneUnits(64f)).clipToBounds(),
                style = ZuneType.Tiny.copy(color = palette.text.copy(alpha = 0.5f)),
            )
        }
    }
}

/**
 * An album in the grid: its cover, and beside it a thin strip with the name running up it in
 * tiny type, after the name of its source when there is a [label] to show. Without a cover the
 * name stands in a faint square.
 */
@Composable
fun AlbumTile(
    album: Album,
    tile: Dp,
    cover: Place,
    modifier: Modifier = Modifier,
    label: String? = null,
    onLongClick: () -> Unit,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val hold = rememberHold()
    val coverSize = tile * (74f / 91f)
    Row(modifier.size(tile).zuneHold(hold, onLongClick, onClick).padding(start = tile * (8f / 91f))) {
        AlbumArt(album.artwork, coverSize, Modifier.trackPlace(cover)) {
            RowText(album.title, ZuneType.Detail, palette.text, Modifier.align(Alignment.BottomStart).padding(zuneUnits(4f)), maxLines = 3)
        }
        Box(Modifier.height(coverSize).fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            RowText(
                withLabel(album.title, label),
                ZuneType.Tiny,
                palette.text,
                Modifier.upright().brightenWith(hold),
            )
        }
    }
}

/** Turns text a quarter turn so it reads bottom to top, giving it the room of its height. */
private fun Modifier.upright(): Modifier = layout { measurable, constraints ->
    val room = if (constraints.hasBoundedHeight) constraints.maxHeight else Constraints.Infinity
    val placeable = measurable.measure(Constraints(maxWidth = room))
    layout(placeable.height, placeable.width) {
        placeable.placeWithLayer((placeable.height - placeable.width) / 2, (placeable.width - placeable.height) / 2) {
            rotationZ = -90f
        }
    }
}

/**
 * The album-row look for anything with a picture and no songs to show under it (a film, a show,
 * a podcast, a book): the picture at the left, cropped square, the name in bold and its [detail]
 * line. Held, the name glows and the detail brightens. Without a picture the name
 * stands in a faint square, as an album's does.
 */
@Composable
fun PictureRow(
    title: String,
    detail: String,
    artwork: String?,
    modifier: Modifier,
    name: Place? = null,
    cover: Place? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val hold = rememberHold()
    Row(modifier.fillMaxWidth().height(zuneUnits(132f)).zuneHold(hold, onLongClick, onClick)) {
        Box(Modifier.padding(top = zuneUnits(2f)).then(if (cover != null) Modifier.trackPlace(cover) else Modifier)) {
            AlbumArt(artwork, zuneUnits(128f)) {
                RowText(title, ZuneType.BigLight, palette.text, Modifier.align(Alignment.BottomStart).padding(zuneUnits(6f)), maxLines = 2)
            }
        }
        Column(Modifier.padding(start = zuneUnits(8f), top = zuneUnits(2f))) {
            RowText(
                title,
                ZuneType.NameTight,
                palette.text,
                Modifier.heightIn(max = zuneUnits(35f)).clipToBounds().then(if (name != null) Modifier.trackPlace(name) else Modifier),
                maxLines = 2,
                glow = hold::level,
            )
            RowText(detail, ZuneType.Line, palette.text, Modifier.brightenWith(hold))
        }
    }
}

/** A small heading over a list, such as how many albums follow. */
@Composable
fun ListHeading(text: String) {
    RowText(
        text,
        ZuneType.Note,
        LocalPalette.current.text.copy(alpha = 0.6f),
        Modifier.padding(start = zuneUnits(8f), bottom = zuneUnits(8f)),
    )
}

/** A place to remember per row, kept across recomposition. */
@Composable
fun rememberPlace(): Place = remember { Place() }
