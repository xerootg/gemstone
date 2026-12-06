package io.github.xerootg.zunelauncher.market

import io.github.xerootg.zunelauncher.ui.hangFrom
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import io.github.xerootg.zunelauncher.media.MarketAlbum
import io.github.xerootg.zunelauncher.media.MarketSong
import io.github.xerootg.zunelauncher.motion.HoldState
import io.github.xerootg.zunelauncher.motion.ZuneMotion
import io.github.xerootg.zunelauncher.motion.rememberHold
import io.github.xerootg.zunelauncher.motion.zuneHold
import io.github.xerootg.zunelauncher.music.AlbumArt
import io.github.xerootg.zunelauncher.music.KeptMarkDrop
import io.github.xerootg.zunelauncher.music.KeptMarkRoom
import io.github.xerootg.zunelauncher.music.OnPhoneMark
import io.github.xerootg.zunelauncher.music.BackdropScrim
import io.github.xerootg.zunelauncher.music.Place
import io.github.xerootg.zunelauncher.ui.RowText
import io.github.xerootg.zunelauncher.ui.brightenWith
import io.github.xerootg.zunelauncher.music.trackPlace
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.ReasonAlpha
import io.github.xerootg.zunelauncher.music.StandIn
import androidx.compose.ui.unit.sp
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.zuneUnits

/**
 * A held picture's look: a soft highlight over it and a thin frame just inside its edge, both
 * lit by the hold. Drawn, so the hold does not recompose the row.
 */
internal fun Modifier.heldFrame(hold: HoldState, color: Color): Modifier = drawWithContent {
    drawContent()
    val level = hold.level
    if (level <= 0f) return@drawWithContent
    drawRect(color, alpha = 0.16f * level)
    val w = size.width / 128f
    drawRect(color, Offset(w / 2f, w / 2f), Size(size.width - w, size.height - w), level, Stroke(w))
}

/**
 * A cover in the two-across grid of new releases: a 124-unit cover in a 132-unit cell. Without a
 * cover the album's name stands in a square that darkens the backdrop, up to three tight lines
 * hanging from a fixed place so a short name and a long one start level. Held, the frame and
 * highlight light up, and they go out at once on release. A screen reader hears the album and its
 * artist once, picture or not.
 */
@Composable
internal fun CoverCell(album: MarketAlbum, cover: Place, onLongClick: () -> Unit, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val hold = rememberHold(settle = 0)
    Box(
        Modifier.size(zuneUnits(132f)).zuneHold(hold, onLongClick, onClick)
            .clearAndSetSemantics { described(album) }
            .padding(start = zuneUnits(8f)),
    ) {
        AlbumArt(album.artwork, zuneUnits(124f), Modifier.trackPlace(cover).heldFrame(hold, palette.text), standIn = darkStandIn()) {
            StandInName(album.title, ZuneType.BigLight, CoverNameLeft, CoverNameTop, CoverNameWidth, CoverNameRoom, lines = 3)
        }
    }
}

// Where a missing cover's name stands on the grid's stand-in square, and the room it is cut to, in units.
private const val CoverNameLeft = 8f
private const val CoverNameTop = 43f
private const val CoverNameWidth = 112f
private const val CoverNameRoom = 74f

/** The stand-in for a missing picture on the marketplace's pages: the page's colour, dim, so it darkens the backdrop. */
@Composable
private fun darkStandIn() = StandIn(LocalPalette.current.background.copy(alpha = 0.4f))

/**
 * A name standing in for a missing picture: up to [lines] lines of [style] from [left] and [top]
 * units into the square, cut at the foot of a [width] by [room] area.
 */
@Composable
private fun StandInName(name: String, style: TextStyle, left: Float, top: Float, width: Float, room: Float, lines: Int) {
    Box(Modifier.offset(zuneUnits(left), zuneUnits(top)).size(zuneUnits(width), zuneUnits(room)).clipToBounds()) {
        RowText(name, style, LocalPalette.current.text, Modifier.hangFrom(0f, style), maxLines = lines)
    }
}

/**
 * Where a pick's name starts down its tile, the tile's height, and the height of its row, which
 * leaves a gap under each tile, in units.
 */
private const val PickNameTop = 58f
private const val PickHeight = 128f
private const val PickRow = 132f

/**
 * A pick: a full-width tile with a band of the cover across it under a wash of the page's
 * colour, and the album's name over it in two lines where two fit below its place, else one. On
 * a dark page the wash is light, as the cover is the point; on a light page the name is dark and
 * would sink into a dark cover, so the wash is as heavy as the light backdrop's lightest. It
 * answers a hold sooner than a library row and lets go at once. A screen reader hears the album
 * and its artist.
 */
@Composable
internal fun PickTile(album: MarketAlbum, name: Place, onLongClick: () -> Unit, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val hold = rememberHold(select = ZuneMotion.SocialHoldSelect, settle = 0)
    val (top, bottom) = if (palette.isDark) 0.25f to 0.1f else BackdropScrim.LIGHT_MIDDLE to BackdropScrim.LIGHT_MIDDLE
    val twoLines = with(LocalDensity.current) { (ZuneType.TileName.lineHeight * 2).toDp() }
    val lines = if (twoLines <= zuneUnits(PickHeight - PickNameTop)) 2 else 1
    Box(
        Modifier.fillMaxWidth().height(zuneUnits(PickRow)).zuneHold(hold, onLongClick, onClick)
            .clearAndSetSemantics { described(album) }
            .padding(horizontal = zuneUnits(8f)),
    ) {
        Box(Modifier.size(zuneUnits(256f), zuneUnits(PickHeight)).clipToBounds().heldFrame(hold, palette.text)) {
            // A square cover wider than the tile, a unit left of it and its top raised above the
            // tile's, so a band across its upper part shows.
            AlbumArt(
                album.artwork,
                zuneUnits(258f),
                Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).offset(x = zuneUnits(-1f), y = zuneUnits(-20f)),
            )
            Box(
                Modifier.size(zuneUnits(256f), zuneUnits(PickHeight)).background(
                    Brush.verticalGradient(listOf(palette.background.copy(alpha = top), palette.background.copy(alpha = bottom))),
                ),
            )
            RowText(
                album.title,
                ZuneType.TileName,
                palette.text,
                Modifier.padding(start = zuneUnits(6f)).hangFrom(PickNameTop, ZuneType.TileName).trackPlace(name),
                maxLines = lines,
                glow = hold::level,
            )
        }
    }
}

/** An album as a screen reader hears a cover or tile of it: its name and artist, as one button. */
private fun SemanticsPropertyReceiver.described(album: MarketAlbum) {
    contentDescription = listOf(album.title, album.artist).filter { it.isNotBlank() }.joinToString(", ")
    role = Role.Button
}

/**
 * A song with its album's picture at the left, its name and a detail line beside it, as the
 * charts list them. Without a picture the album's name stands in a dark square, up to three
 * lines from a fixed place. It answers a hold sooner than a library row. A song kept on the
 * phone ([onPhone]) has the small dimmed mark before its detail line.
 */
@Composable
internal fun PictureSongRow(song: MarketSong, name: Place, onPhone: Boolean = false, onLongClick: () -> Unit, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val hold = rememberHold(select = ZuneMotion.SocialHoldSelect)
    Box(Modifier.fillMaxWidth().height(zuneUnits(64f)).zuneHold(hold, onLongClick, onClick).clipToBounds()) {
        AlbumArt(song.artwork, zuneUnits(60f), Modifier.padding(start = zuneUnits(8f), top = zuneUnits(2f)).heldFrame(hold, palette.text), standIn = darkStandIn()) {
            StandInName(song.album, SongStandIn, 6f, 13f, 50f, 42f, lines = 3)
        }
        RowText(song.title, ZuneType.Song, palette.text, Modifier.padding(start = zuneUnits(76f)).hangFrom(8f, ZuneType.Song).trackPlace(name), glow = hold::level)
        if (onPhone) OnPhoneMark(76f, 33f + KeptMarkDrop, hold)
        RowText(
            song.artist,
            ZuneType.Detail,
            palette.text,
            Modifier.padding(start = zuneUnits(76f + if (onPhone) KeptMarkRoom else 0f)).hangFrom(33f, ZuneType.Detail).brightenWith(hold),
        )
    }
}

/** An album's name standing in for its missing picture in a song row, lines set close. */
private val SongStandIn = ZuneType.Detail.copy(lineHeight = 20.sp)

/**
 * A row of one name, such as a genre or an artist. A row that is one of a set of choices has
 * [selected] set, and the chosen one is marked in the accent; a row that cannot be used is greyed
 * with [blocked] under it saying why. A screen reader hears either state.
 */
@Composable
internal fun NameRow(
    name: String,
    place: Place,
    selected: Boolean? = null,
    blocked: String? = null,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val hold = rememberHold()
    val usable = blocked == null
    Box(
        Modifier.fillMaxWidth().height(zuneUnits(64f))
            .then(if (usable) Modifier.zuneHold(hold, null, onClick) else Modifier)
            .semantics(mergeDescendants = true) {
                if (selected != null) {
                    this.selected = selected
                    role = Role.RadioButton
                } else {
                    role = Role.Button
                }
                if (!usable) disabled()
            },
    ) {
        val color = when {
            !usable -> palette.text.copy(alpha = 0.4f)
            selected == true -> palette.accent
            else -> palette.text
        }
        RowText(name, ZuneType.Name, color, Modifier.padding(start = zuneUnits(8f)).hangFrom(10f, ZuneType.Name).trackPlace(place), glow = hold::level)
        if (blocked != null) {
            RowText(blocked, ZuneType.Detail, palette.text.copy(alpha = ReasonAlpha), Modifier.padding(start = zuneUnits(9f)).hangFrom(33f, ZuneType.Detail))
        }
    }
}
