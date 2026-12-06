package io.github.xerootg.zunelauncher.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.sp
import io.github.xerootg.zunelauncher.motion.ZuneMotion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import io.github.xerootg.zunelauncher.media.Album
import io.github.xerootg.zunelauncher.motion.HoldState
import io.github.xerootg.zunelauncher.motion.rememberHold
import io.github.xerootg.zunelauncher.motion.zuneHold
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.GlyphMark
import io.github.xerootg.zunelauncher.ui.RoundButton
import io.github.xerootg.zunelauncher.ui.RoundSpec
import io.github.xerootg.zunelauncher.ui.RowText
import io.github.xerootg.zunelauncher.ui.TypeRule
import io.github.xerootg.zunelauncher.ui.TypeText
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.baselineAt
import io.github.xerootg.zunelauncher.ui.brightenWith
import io.github.xerootg.zunelauncher.ui.hangFrom
import io.github.xerootg.zunelauncher.ui.rootRect
import io.github.xerootg.zunelauncher.ui.zuneUnits

/** Remembers where something was last laid out, for a hero to fly from; not state, so it never recomposes. */
class Place {
    var rect: Rect? = null
}

fun Modifier.trackPlace(place: Place): Modifier = onGloballyPositioned { place.rect = it.rootRect() }

/**
 * A song, or anything else listed the same way: its name and a detail line, 64 units tall. In
 * the song list of now playing the position in the queue stands at the left and [highlight]
 * marks the current song. A row with nothing to offer on a hold passes no [onLongClick]. With
 * no detail the name sits lower, where an album page's larger names sit. An item kept on the
 * phone ([onPhone]) has a small dimmed mark where the detail line starts, the line moved past it.
 */
@Composable
fun SongRow(
    title: String,
    detail: String?,
    modifier: Modifier = Modifier,
    number: String? = null,
    highlight: Boolean = false,
    style: TextStyle = ZuneType.Song,
    onPhone: Boolean = false,
    onLongClick: (() -> Unit)?,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val hold = rememberHold()
    val left = if (number != null) 52f else 8f
    Box(modifier.fillMaxWidth().height(zuneUnits(64f)).zuneHold(hold, onLongClick, onClick).clipToBounds()) {
        if (number != null) {
            // Its baseline meets the name's; faint at rest and brightening with the detail line.
            TypeText(
                number,
                ZuneType.TrackNumber.copy(color = palette.text, textAlign = TextAlign.End),
                Modifier.width(zuneUnits(42f)).hangFrom(12f, ZuneType.TrackNumber).brightenWith(hold),
            )
        }
        RowText(
            title,
            style,
            if (highlight) palette.accent else palette.text,
            Modifier.padding(start = zuneUnits(left)).then(
                // Alone, the name keeps one baseline whatever its size, so a smaller name sits
                // where the album page's larger one does rather than riding up.
                if (detail == null) Modifier.baselineAt(LoneNameBaseline) else Modifier.hangFrom(8f, style),
            ),
            glow = hold::level,
        )
        if (onPhone) OnPhoneMark(left + 1f, if (detail != null) 33f + KeptMarkDrop else KeptMarkAloneTop, hold)
        if (detail != null) {
            RowText(
                detail,
                ZuneType.Detail,
                palette.text,
                Modifier.padding(start = zuneUnits(left + 1f + if (onPhone) KeptMarkRoom else 0f)).hangFrom(33f, ZuneType.Detail).brightenWith(hold),
            )
        }
    }
}

/**
 * The quiet mark of an item kept on the phone, with its top left at [start], [top] units: the
 * line it leads moves [KeptMarkRoom] units right to make room. Faint at rest, it brightens with
 * that line while the row is [hold]ed, up to the same [held].
 */
@Composable
internal fun OnPhoneMark(start: Float, top: Float, hold: HoldState, held: Float = 1f) {
    GlyphMark(
        ZuneIcon.Install,
        zuneUnits(KeptMark),
        LocalPalette.current.text,
        Modifier.padding(start = zuneUnits(start), top = zuneUnits(top)).brightenWith(hold, held).semantics { contentDescription = "on the phone" },
    )
}

/** The kept mark's size, and the room it and the gap after it take. */
private const val KeptMark = 12f
internal const val KeptMarkRoom = KeptMark + 5f

/**
 * How far the kept mark's top sits below where the line it leads hangs, so it stands level with
 * the line's letters: a detail line's, or the smaller line of a picture row; and its top under a
 * lone name.
 */
internal const val KeptMarkDrop = 6f
private const val KeptMarkLineDrop = 5f
private const val KeptMarkAloneTop = 46f

/** Where a song row's name sits with no detail under it: the album page's names hung 14 down. */
private val LoneNameBaseline = TypeRule.baselineBelow(14f, ZuneType.AlbumSong.fontSize.value)

/**
 * An artist or a genre: a round play button at the left, the name in the heaviest weight, and
 * under it a strip of tiny covers of its albums, followed by [label], the name of its source,
 * when the owner needs to tell sources apart. [name] records where the name sits, for the page
 * header to grow out of.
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
        // The button's middle stands 27 in and 24 down, above the row's middle, beside the name.
        val half = RoundSpec.Row.icon / 2f
        RoundButton(
            ZuneIcon.Play,
            RoundSpec.Row,
            glowDelay = 8,
            description = "play $title",
            iconAlignment = Alignment.TopStart,
            iconPadding = PaddingValues(start = zuneUnits(RowPlayX - half), top = zuneUnits(RowPlayY - half)),
            onClick = onPlay,
        )
        RowText(
            title,
            ZuneType.Name,
            palette.text,
            Modifier.padding(start = zuneUnits(52f)).hangFrom(10f, ZuneType.Name).trackPlace(name),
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

// Where the middle of an artist row's play button stands, in units from the row's top left.
private const val RowPlayX = 27f
private const val RowPlayY = 24f

// Where an album row's parts stand, in units from the row's top left: the name and the line
// under it hang at fixed places whether the name takes one line or two.
private const val AlbumTextLeft = 136f
private const val AlbumNameTop = 2f
private const val AlbumNameRoom = 35f
private const val AlbumLineTop = 33f

// The name's wrapping width: a little past the screen's edge, where it is cut.
private const val AlbumNameWidth = 140f

/** The stand-in for a missing cover in a row: the page's colour, dim, one unit in from each edge. */
@Composable
private fun rowStandIn() = StandIn(LocalPalette.current.background.copy(alpha = 0.4f), zuneUnits(1f))

/**
 * An album in a list: the cover at the left with a small play button in its corner, the name
 * in the heaviest weight, the artist, and the album's song names in tiny type as a texture
 * underneath. Each part has its own place, so a one-line name leaves a gap above the artist.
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
    Box(modifier.fillMaxWidth().height(zuneUnits(132f)).zuneHold(hold, onLongClick, onClick)) {
        // Two units wider than the cover, so the button standing out past its edge is still inside
        // its parent, where a touch on it reaches it.
        Box(Modifier.width(zuneUnits(130f))) {
            Box(Modifier.trackPlace(cover).coverHighlight(hold)) {
                AlbumArt(album.artwork, zuneUnits(128f), standIn = rowStandIn()) { MissingCoverName(album.title) }
            }
            RoundButton(
                ZuneIcon.Play,
                RoundSpec.Corner,
                Modifier.align(Alignment.TopEnd).offset(y = zuneUnits(2f)),
                description = "play ${album.title}",
                onClick = onPlay,
            )
        }
        AlbumName(album.title, name, hold)
        RowText(
            album.artist,
            ZuneType.Line,
            palette.text,
            Modifier.padding(start = zuneUnits(AlbumTextLeft)).hangFrom(AlbumLineTop, ZuneType.Line).brightenWith(hold, held = 0.8f),
        )
        TinyBlock(songs.joinToString("  "))
    }
}

/**
 * Tiny faint type under a picture row's text, a texture more than something to read, so a screen
 * reader passes over it rather than read it as part of every row.
 */
@Composable
private fun TinyBlock(text: String) {
    // The block shows a few lines; laying out a whole overview in every row as it scrolls by
    // would cost for nothing.
    val shown = text.take(TinyBlockChars)
    // It lies a little behind the row, so it draws slightly smaller from its corner.
    Box(
        Modifier.padding(start = zuneUnits(144f), top = zuneUnits(50f)).size(zuneUnits(120f), zuneUnits(64f))
            .graphicsLayer {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = TinyScale
                scaleY = TinyScale
            }
            .clipToBounds().clearAndSetSemantics {},
    ) {
        TypeText(
            shown,
            ZuneType.Tiny.copy(color = LocalPalette.current.text.copy(alpha = 0.5f)),
            Modifier.hangFrom(0f, ZuneType.Tiny),
            maxLines = Int.MAX_VALUE,
        )
    }
}

/** More characters than [TinyBlock]'s room can show at the tiny size. */
private const val TinyBlockChars = 300

/** How much smaller the tiny block draws, standing a little behind the row. */
private val TinyScale = ZuneMotion.depthScale(40f)

/** An album row's name: up to two tight lines, cut off below [AlbumNameRoom] units. */
@Composable
private fun AlbumName(title: String, name: Place?, hold: HoldState) {
    RowText(
        title,
        ZuneType.NameTight,
        LocalPalette.current.text,
        Modifier.padding(start = zuneUnits(AlbumTextLeft))
            .wrapContentWidth(Alignment.Start, unbounded = true)
            .width(zuneUnits(AlbumNameWidth))
            .heightIn(max = zuneUnits(AlbumNameTop + AlbumNameRoom))
            .clipToBounds()
            .hangFrom(AlbumNameTop, ZuneType.NameTight)
            .then(if (name != null) Modifier.trackPlace(name) else Modifier),
        maxLines = 2,
        glow = hold::level,
    )
}

/**
 * The name standing in for a missing cover: up to three tight lines from 47 units down and 8 in,
 * cut off at the foot of a 116 by 74 area.
 */
@Composable
private fun MissingCoverName(title: String) {
    Box(Modifier.offset(zuneUnits(8f), zuneUnits(47f)).size(zuneUnits(116f), zuneUnits(74f)).clipToBounds()) {
        RowText(title, ZuneType.BigLight, LocalPalette.current.text, Modifier.hangFrom(0f, ZuneType.BigLight), maxLines = 3)
    }
}

// The held look of a cover: a thin frame on it and a soft light reaching past it on every side.
private const val CoverFrame = 1f
private const val CoverLight = 158f

/**
 * Lights a 128-unit cover while its row is held: a thin frame on its edge and a soft highlight
 * 158 units across behind it, both following the hold's first stage. On a light page the
 * highlight would be drawn in the dark text colour, a smudge rather than a light, so there only
 * the frame shows.
 */
private fun Modifier.coverHighlight(hold: HoldState): Modifier = composed {
    val palette = LocalPalette.current
    val colour = palette.text
    val unit = zuneUnits(1f)
    drawBehind {
        val level = hold.level
        if (level <= 0f || !palette.isDark) return@drawBehind
        val u = unit.toPx()
        val radius = CoverLight * u / 2f
        drawCircle(Brush.radialGradient(listOf(colour.copy(alpha = 0.3f * level), colour.copy(alpha = 0f)), center, radius), radius, center)
    }.drawWithContent {
        drawContent()
        val level = hold.level
        if (level <= 0f) return@drawWithContent
        val stroke = CoverFrame * unit.toPx()
        drawRect(colour.copy(alpha = level), Offset(stroke / 2f, stroke / 2f), Size(size.width - stroke, size.height - stroke), style = Stroke(stroke))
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
    val unit = tile / 91f
    val coverSize = unit * 74f
    Row(modifier.size(tile).zuneHold(hold, onLongClick, onClick).padding(start = unit * 8f)) {
        AlbumArt(album.artwork, coverSize, Modifier.trackPlace(cover), standIn = StandIn(palette.background.copy(alpha = 0.4f))) {
            // From the top of a 66 by 42 area 6 in and 27 down the cover, cut at its foot.
            Box(Modifier.offset(unit * 6f, unit * 27f).size(unit * 66f, unit * 42f).clipToBounds()) {
                RowText(album.title, TileTitle, palette.text, Modifier.hangFrom(0f, TileTitle), maxLines = 3)
            }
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

/** An album's name standing in for its missing cover in the grid, lines set close. */
private val TileTitle = ZuneType.Detail.copy(lineHeight = 20.sp)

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
 * line. Held, the name glows, the detail brightens and the picture lights. Without a picture the
 * name stands in a faint square, as an album's does. [onPlay] puts the small play button in the
 * picture's corner ([cornerIcon] and [cornerDescription] make it another action's button), and [texture] fills the space under the text with tiny type, as an album's
 * song names do. An item kept on the phone ([onPhone]) has the small dimmed mark before its line.
 */
@Composable
fun PictureRow(
    title: String,
    detail: String,
    artwork: String?,
    modifier: Modifier,
    name: Place? = null,
    cover: Place? = null,
    texture: String? = null,
    onPhone: Boolean = false,
    onPlay: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    cornerIcon: ZuneIcon = ZuneIcon.Play,
    cornerDescription: String = "play $title",
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val hold = rememberHold()
    Box(modifier.fillMaxWidth().height(zuneUnits(132f)).zuneHold(hold, onLongClick, onClick)) {
        // As an album row's, two units wider than the picture so the corner button stays inside.
        Box(Modifier.width(zuneUnits(130f))) {
            Box((if (cover != null) Modifier.trackPlace(cover) else Modifier).coverHighlight(hold)) {
                AlbumArt(artwork, zuneUnits(128f), standIn = rowStandIn()) { MissingCoverName(title) }
            }
            if (onPlay != null) {
                RoundButton(
                    cornerIcon,
                    RoundSpec.Corner,
                    Modifier.align(Alignment.TopEnd).offset(y = zuneUnits(2f)),
                    description = cornerDescription,
                    onClick = onPlay,
                )
            }
        }
        if (!texture.isNullOrBlank()) TinyBlock(texture)
        AlbumName(title, name, hold)
        if (onPhone) OnPhoneMark(AlbumTextLeft, AlbumLineTop + KeptMarkLineDrop, hold, held = 0.8f)
        RowText(
            detail,
            ZuneType.Line,
            palette.text,
            Modifier.padding(start = zuneUnits(AlbumTextLeft + if (onPhone) KeptMarkRoom else 0f)).hangFrom(AlbumLineTop, ZuneType.Line).brightenWith(hold, held = 0.8f),
        )
    }
}

/**
 * A small heading over a list, such as how many albums follow: a block [room] units tall with the
 * heading hanging 16 down in it. Right under a toolbar, the toolbar leaves no gap of its own; an
 * item page passes [ToolbarGapRoom] so the heading fills the toolbar's own gap and the list
 * starts where it would without it. Over song rows, which are shorter, the block is
 * [SongHeadingRoom] tall.
 */
@Composable
fun ListHeading(text: String, room: Float = 38f) {
    Box(Modifier.fillMaxWidth().height(zuneUnits(room))) {
        RowText(
            text,
            ZuneType.Heading,
            LocalPalette.current.text.copy(alpha = 0.6f),
            Modifier.padding(start = zuneUnits(8f)).hangFrom(16f, ZuneType.Heading),
        )
    }
}

/** The gap a toolbar leaves under itself on an item page, for a heading to stand in. */
const val ToolbarGapRoom = 29f

/** The height of the block a heading over song rows takes. */
const val SongHeadingRoom = 34f

/** A place to remember per row, kept across recomposition. */
@Composable
fun rememberPlace(): Place = remember { Place() }
