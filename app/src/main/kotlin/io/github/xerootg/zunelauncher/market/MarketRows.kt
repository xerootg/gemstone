package io.github.xerootg.zunelauncher.market

import io.github.xerootg.zunelauncher.ui.hangFrom
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import io.github.xerootg.zunelauncher.music.BackdropScrim
import io.github.xerootg.zunelauncher.music.Place
import io.github.xerootg.zunelauncher.ui.RowText
import io.github.xerootg.zunelauncher.ui.brightenWith
import io.github.xerootg.zunelauncher.music.trackPlace
import io.github.xerootg.zunelauncher.ui.LocalPalette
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
 * cover the album's name stands in the faint square. Held, the frame and highlight light up, and
 * they go out at once on release. A screen reader hears the album and its artist once, picture or
 * not.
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
        AlbumArt(album.artwork, zuneUnits(124f), Modifier.trackPlace(cover).heldFrame(hold, palette.text)) {
            RowText(album.title, ZuneType.BigLight, palette.text, Modifier.align(Alignment.BottomStart).padding(zuneUnits(6f)), maxLines = 2)
        }
    }
}

/** Where a pick's name starts down its tile, in units, and so how much of the tile is left for it. */
private const val PickNameTop = 58f
private const val PickHeight = 128f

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
        Modifier.fillMaxWidth().height(zuneUnits(PickHeight)).zuneHold(hold, onLongClick, onClick)
            .clearAndSetSemantics { described(album) }
            .padding(horizontal = zuneUnits(8f)),
    ) {
        Box(Modifier.size(zuneUnits(256f), zuneUnits(PickHeight)).clipToBounds().heldFrame(hold, palette.text)) {
            // A square cover wider than the tile, its top raised above the tile's, so a band
            // across its upper part shows.
            AlbumArt(
                album.artwork,
                zuneUnits(258f),
                Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).offset(y = zuneUnits(-20f)),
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
 * charts list them. It answers a hold sooner than a library row.
 */
@Composable
internal fun PictureSongRow(song: MarketSong, name: Place, onLongClick: () -> Unit, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val hold = rememberHold(select = ZuneMotion.SocialHoldSelect)
    Box(Modifier.fillMaxWidth().height(zuneUnits(64f)).zuneHold(hold, onLongClick, onClick).clipToBounds()) {
        AlbumArt(song.artwork, zuneUnits(60f), Modifier.padding(start = zuneUnits(8f), top = zuneUnits(2f)).heldFrame(hold, palette.text)) {
            RowText(song.album, ZuneType.Detail, palette.text, Modifier.align(Alignment.BottomStart).padding(zuneUnits(3f)), maxLines = 2)
        }
        RowText(song.title, ZuneType.Song, palette.text, Modifier.padding(start = zuneUnits(76f)).hangFrom(8f, ZuneType.Song).trackPlace(name), glow = hold::level)
        RowText(song.artist, ZuneType.Detail, palette.text, Modifier.padding(start = zuneUnits(76f)).hangFrom(33f, ZuneType.Detail).brightenWith(hold))
    }
}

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
            RowText(blocked, ZuneType.Detail, palette.text.copy(alpha = 0.6f), Modifier.padding(start = zuneUnits(8f)).hangFrom(36f, ZuneType.Detail))
        }
    }
}

/**
 * Words that act on a tap and glow while pressed: two blurred copies light at the touch and die
 * away over eight frames after. [touch] shapes the area that takes the tap, around the words at
 * its top left, where the words alone would be too small a target; [modifier] is the words'.
 */
@Composable
internal fun PressText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    touch: Modifier = Modifier,
    onClick: (() -> Unit)?,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val glow = remember { Animatable(0f) }
    LaunchedEffect(pressed) {
        if (pressed) glow.snapTo(1f) else glow.animateTo(0f, tween(ZuneMotion.frames(8), easing = LinearEasing))
    }
    Box(if (onClick == null) touch else touch.clickable(source, indication = null, role = Role.Button, onClick = onClick)) {
        RowText(text, style, color, modifier, maxLines = maxLines, glow = { glow.value })
    }
}
