package io.github.xerootg.gemstone.music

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
import io.github.xerootg.gemstone.motion.GemMotion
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
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import io.github.xerootg.gemstone.ui.LocalFirmwareChrome
import kotlin.math.roundToInt
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import io.github.xerootg.gemstone.media.Album
import io.github.xerootg.gemstone.motion.HoldState
import io.github.xerootg.gemstone.motion.rememberHold
import io.github.xerootg.gemstone.motion.gemHold
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.GlyphMark
import io.github.xerootg.gemstone.ui.RoundButton
import io.github.xerootg.gemstone.ui.RoundSpec
import io.github.xerootg.gemstone.ui.RowText
import io.github.xerootg.gemstone.ui.TypeText
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.baselineAt
import io.github.xerootg.gemstone.ui.baselineBelow
import io.github.xerootg.gemstone.ui.brightenWith
import io.github.xerootg.gemstone.ui.hangFrom
import io.github.xerootg.gemstone.ui.rootRect
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.chosenAlpha

/** Remembers where something was last laid out, for a hero to fly from; not state, so it never recomposes. */
class Place {
    var rect: Rect? = null
}

fun Modifier.trackPlace(place: Place): Modifier = onGloballyPositioned { place.rect = it.rootRect() }

/**
 * A song, or anything else listed the same way: its name and a detail line, 64 units tall. In
 * the song list of now playing the position in the queue stands at the left and [playing] marks
 * the current song: it at full brightness, the others dimmed, and with no current song known
 * ([playing] null) none is dimmed. A row with nothing to offer on a hold passes no [onLongClick]. With
 * no detail the name sits lower, where an album page's larger names sit. An item kept on the
 * phone ([onPhone]) has a small dimmed mark where the detail line starts, the line moved past it.
 */
@Composable
fun SongRow(
    title: String,
    detail: String?,
    modifier: Modifier = Modifier,
    number: String? = null,
    playing: Boolean? = null,
    style: TextStyle = GemType.Song,
    onPhone: Boolean = false,
    onLongClick: (() -> Unit)?,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val hold = rememberHold()
    val left = if (number != null) 52f else 8f
    Box(modifier.fillMaxWidth().height(gemUnits(64f)).gemHold(hold, onLongClick, onClick).clipToBounds()) {
        if (number != null) {
            // Its baseline meets the name's; faint at rest and brightening with the detail line.
            TypeText(
                number,
                GemType.TrackNumber.copy(color = palette.text, textAlign = TextAlign.End),
                Modifier.width(gemUnits(42f)).hangFrom(12f, GemType.TrackNumber).brightenWith(hold),
            )
        }
        RowText(
            title,
            style,
            palette.text.copy(alpha = playing?.let(::chosenAlpha) ?: 1f),
            Modifier.padding(start = gemUnits(left)).then(
                // Alone, the name keeps one baseline whatever its size, so a smaller name sits
                // where the album page's larger one does rather than riding up.
                if (detail == null) Modifier.baselineAt(baselineBelow(LoneNameTop, GemType.AlbumSong)) else Modifier.hangFrom(8f, style),
            ),
            glow = hold::level,
        )
        if (onPhone) OnPhoneMark(left + 1f, if (detail != null) 33f + KeptMarkDrop else KeptMarkAloneTop, hold)
        if (detail != null) {
            RowText(
                detail,
                GemType.Detail,
                palette.text,
                Modifier.padding(start = gemUnits(left + 1f + if (onPhone) KeptMarkRoom else 0f)).hangFrom(33f, GemType.Detail).brightenWith(hold),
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
        GemIcon.Install,
        gemUnits(KeptMark),
        LocalPalette.current.text,
        Modifier.padding(start = gemUnits(start), top = gemUnits(top)).brightenWith(hold, held).semantics { contentDescription = "on the phone" },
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

/** Where a song row's name hangs with no detail under it: as the album page's names do, 14 down. */
private const val LoneNameTop = 14f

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
    Box(modifier.fillMaxWidth().height(gemUnits(64f)).gemHold(hold, onLongClick, onClick)) {
        // The button's middle stands 27 in and 24 down, above the row's middle, beside the name.
        val half = RoundSpec.Row.icon / 2f
        RoundButton(
            GemIcon.Play,
            RoundSpec.Row,
            glowDelay = 8,
            description = "play $title",
            iconAlignment = Alignment.TopStart,
            iconPadding = PaddingValues(start = gemUnits(RowPlayX - half), top = gemUnits(RowPlayY - half)),
            onClick = onPlay,
        )
        RowText(
            title,
            GemType.Name,
            palette.text,
            Modifier.padding(start = gemUnits(52f)).hangFrom(10f, GemType.Name).trackPlace(name),
            glow = hold::level,
        )
        Row(
            Modifier.padding(start = gemUnits(53f), top = gemUnits(34f)).graphicsLayer { alpha = 0.6f },
            horizontalArrangement = Arrangement.spacedBy(gemUnits(4f)),
        ) {
            for (cover in covers.take(10)) AlbumArt(cover, gemUnits(16f))
            if (label != null) RowText(label, GemType.Detail, palette.text, Modifier.align(Alignment.CenterVertically))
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
private fun rowStandIn() = StandIn(LocalPalette.current.background.copy(alpha = 0.4f), gemUnits(1f))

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
    Box(modifier.fillMaxWidth().height(gemUnits(132f)).gemHold(hold, onLongClick, onClick)) {
        // Two units wider than the cover, so the button standing out past its edge is still inside
        // its parent, where a touch on it reaches it.
        Box(Modifier.width(gemUnits(130f))) {
            Box(Modifier.trackPlace(cover).coverHighlight(hold)) {
                AlbumArt(album.artwork, gemUnits(128f), standIn = rowStandIn()) { MissingCoverName(album.title) }
            }
            RoundButton(
                GemIcon.Play,
                RoundSpec.Corner,
                Modifier.align(Alignment.TopEnd).offset(y = gemUnits(2f)),
                description = "play ${album.title}",
                onClick = onPlay,
            )
        }
        AlbumName(album.title, name, hold)
        RowText(
            album.artist,
            GemType.Line,
            palette.text,
            Modifier.padding(start = gemUnits(AlbumTextLeft)).hangFrom(AlbumLineTop, GemType.Line).brightenWith(hold, held = 0.8f),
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
        Modifier.padding(start = gemUnits(144f), top = gemUnits(50f)).size(gemUnits(120f), gemUnits(64f))
            .graphicsLayer {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = TinyScale
                scaleY = TinyScale
            }
            .clipToBounds().clearAndSetSemantics {},
    ) {
        TypeText(
            shown,
            GemType.Tiny.copy(color = LocalPalette.current.text.copy(alpha = 0.5f)),
            Modifier.hangFrom(0f, GemType.Tiny),
            maxLines = Int.MAX_VALUE,
        )
    }
}

/** More characters than [TinyBlock]'s room can show at the tiny size. */
private const val TinyBlockChars = 300

/** How much smaller the tiny block draws, standing a little behind the row. */
private val TinyScale = GemMotion.depthScale(40f)

/** An album row's name: up to two tight lines, cut off below [AlbumNameRoom] units. */
@Composable
private fun AlbumName(title: String, name: Place?, hold: HoldState) {
    RowText(
        title,
        GemType.NameTight,
        LocalPalette.current.text,
        Modifier.padding(start = gemUnits(AlbumTextLeft))
            .wrapContentWidth(Alignment.Start, unbounded = true)
            .width(gemUnits(AlbumNameWidth))
            .heightIn(max = gemUnits(AlbumNameTop + AlbumNameRoom))
            .clipToBounds()
            .hangFrom(AlbumNameTop, GemType.NameTight)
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
    Box(Modifier.offset(gemUnits(8f), gemUnits(47f)).size(gemUnits(116f), gemUnits(74f)).clipToBounds()) {
        RowText(title, GemType.BigLight, LocalPalette.current.text, Modifier.hangFrom(0f, GemType.BigLight), maxLines = 3)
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
    val starHalo = LocalFirmwareChrome.current.starHalo
    val colour = palette.text
    val unit = gemUnits(1f)
    drawBehind {
        val level = hold.level
        if (level <= 0f || !palette.isDark) return@drawBehind
        val u = unit.toPx()
        val diameter = CoverLight * u
        if (starHalo != null) {
            val px = diameter.roundToInt().coerceAtLeast(1)
            drawImage(
                image = starHalo,
                dstOffset = IntOffset((center.x - px / 2f).roundToInt(), (center.y - px / 2f).roundToInt()),
                dstSize = IntSize(px, px),
                alpha = (0.45f * level).coerceIn(0f, 1f),
                colorFilter = ColorFilter.tint(colour, BlendMode.SrcIn),
            )
        } else {
            val radius = diameter / 2f
            drawCircle(Brush.radialGradient(listOf(colour.copy(alpha = 0.3f * level), colour.copy(alpha = 0f)), center, radius), radius, center)
        }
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
    Row(modifier.size(tile).gemHold(hold, onLongClick, onClick).padding(start = unit * 8f)) {
        AlbumArt(album.artwork, coverSize, Modifier.trackPlace(cover), standIn = StandIn(palette.background.copy(alpha = 0.4f))) {
            // From the top of a 66 by 42 area 6 in and 27 down the cover, cut at its foot.
            Box(Modifier.offset(unit * 6f, unit * 27f).size(unit * 66f, unit * 42f).clipToBounds()) {
                RowText(album.title, TileTitle, palette.text, Modifier.hangFrom(0f, TileTitle), maxLines = 3)
            }
        }
        Box(Modifier.height(coverSize).fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            RowText(
                withLabel(album.title, label),
                GemType.Tiny,
                palette.text,
                Modifier.upright().brightenWith(hold),
            )
        }
    }
}

/** An album's name standing in for its missing cover in the grid, lines set close. */
private val TileTitle = GemType.Detail.copy(lineHeight = 20.sp)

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
    cornerIcon: GemIcon = GemIcon.Play,
    cornerDescription: String = "play $title",
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val hold = rememberHold()
    Box(modifier.fillMaxWidth().height(gemUnits(132f)).gemHold(hold, onLongClick, onClick)) {
        // As an album row's, two units wider than the picture so the corner button stays inside.
        Box(Modifier.width(gemUnits(130f))) {
            Box((if (cover != null) Modifier.trackPlace(cover) else Modifier).coverHighlight(hold)) {
                AlbumArt(artwork, gemUnits(128f), standIn = rowStandIn()) { MissingCoverName(title) }
            }
            if (onPlay != null) {
                RoundButton(
                    cornerIcon,
                    RoundSpec.Corner,
                    Modifier.align(Alignment.TopEnd).offset(y = gemUnits(2f)),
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
            GemType.Line,
            palette.text,
            Modifier.padding(start = gemUnits(AlbumTextLeft + if (onPhone) KeptMarkRoom else 0f)).hangFrom(AlbumLineTop, GemType.Line).brightenWith(hold, held = 0.8f),
        )
    }
}

/** A place to remember per row, kept across recomposition. */
@Composable
fun rememberPlace(): Place = remember { Place() }
