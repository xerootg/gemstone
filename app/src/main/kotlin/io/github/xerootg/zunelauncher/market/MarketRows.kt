package io.github.xerootg.zunelauncher.market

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.TextStyle
import io.github.xerootg.zunelauncher.media.MarketAlbum
import io.github.xerootg.zunelauncher.media.MarketSong
import io.github.xerootg.zunelauncher.motion.HoldState
import io.github.xerootg.zunelauncher.motion.ZuneMotion
import io.github.xerootg.zunelauncher.motion.rememberHold
import io.github.xerootg.zunelauncher.motion.zuneHold
import io.github.xerootg.zunelauncher.music.AlbumArt
import io.github.xerootg.zunelauncher.music.Place
import io.github.xerootg.zunelauncher.music.RowText
import io.github.xerootg.zunelauncher.music.brightenWith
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
 * cover the album's name stands in the faint square. Held, the frame and highlight light up.
 */
@Composable
internal fun CoverCell(album: MarketAlbum, cover: Place, onLongClick: () -> Unit, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val hold = rememberHold()
    Box(Modifier.size(zuneUnits(132f)).zuneHold(hold, onLongClick, onClick).padding(start = zuneUnits(8f))) {
        AlbumArt(album.artwork, zuneUnits(124f), Modifier.trackPlace(cover).heldFrame(hold, palette.text)) {
            RowText(album.title, ZuneType.BigLight, palette.text, Modifier.align(Alignment.BottomStart).padding(zuneUnits(6f)), maxLines = 2)
        }
    }
}

/**
 * A pick: a full-width tile with a band of the cover across it under a light wash, and the
 * album's name over it in two lines at most. It answers a hold sooner than a library row.
 */
@Composable
internal fun PickTile(album: MarketAlbum, name: Place, onLongClick: () -> Unit, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val hold = rememberHold(select = ZuneMotion.SocialHoldSelect)
    Box(
        Modifier.fillMaxWidth().height(zuneUnits(128f)).zuneHold(hold, onLongClick, onClick)
            .padding(horizontal = zuneUnits(8f), vertical = zuneUnits(4f)),
    ) {
        Box(Modifier.size(zuneUnits(256f), zuneUnits(120f)).clipToBounds().heldFrame(hold, palette.text)) {
            // A square cover wider than the tile, raised so a band across its middle shows.
            AlbumArt(album.artwork, zuneUnits(258f), Modifier.requiredSize(zuneUnits(258f)).offset(y = zuneUnits(-20f)))
            Box(
                Modifier.size(zuneUnits(256f), zuneUnits(120f)).background(
                    Brush.verticalGradient(listOf(palette.background.copy(alpha = 0.25f), palette.background.copy(alpha = 0.1f))),
                ),
            )
            RowText(
                album.title,
                ZuneType.TileName,
                palette.text,
                Modifier.padding(start = zuneUnits(6f), top = zuneUnits(54f)).heightIn(max = zuneUnits(56f)).clipToBounds().trackPlace(name),
                maxLines = 2,
                glow = hold::level,
            )
        }
    }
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
        RowText(song.title, ZuneType.Song, palette.text, Modifier.padding(start = zuneUnits(76f), top = zuneUnits(8f)).trackPlace(name), glow = hold::level)
        RowText(song.artist, ZuneType.Detail, palette.text, Modifier.padding(start = zuneUnits(76f), top = zuneUnits(33f)).brightenWith(hold))
    }
}

/**
 * A row of one name, such as a genre or an artist. [highlight] marks the one chosen; a row that
 * cannot be used is greyed with [blocked] under it saying why.
 */
@Composable
internal fun NameRow(
    name: String,
    place: Place,
    highlight: Boolean = false,
    blocked: String? = null,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val hold = rememberHold()
    val usable = blocked == null
    Box(Modifier.fillMaxWidth().height(zuneUnits(64f)).then(if (usable) Modifier.zuneHold(hold, null, onClick) else Modifier)) {
        val color = when {
            !usable -> palette.text.copy(alpha = 0.4f)
            highlight -> palette.accent
            else -> palette.text
        }
        RowText(name, ZuneType.Name, color, Modifier.padding(start = zuneUnits(8f), top = zuneUnits(10f)).trackPlace(place), glow = hold::level)
        if (blocked != null) {
            RowText(blocked, ZuneType.Detail, palette.text.copy(alpha = 0.6f), Modifier.padding(start = zuneUnits(8f), top = zuneUnits(36f)))
        }
    }
}

/**
 * Words that act on a tap and glow while pressed: two blurred copies light at the touch and die
 * away over eight frames after.
 */
@Composable
internal fun PressText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, maxLines: Int = 1, onClick: (() -> Unit)?) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val glow = remember { Animatable(0f) }
    LaunchedEffect(pressed) {
        if (pressed) glow.snapTo(1f) else glow.animateTo(0f, tween(ZuneMotion.frames(8), easing = LinearEasing))
    }
    RowText(
        text,
        style,
        color,
        if (onClick == null) modifier else modifier.clickable(source, indication = null, onClick = onClick),
        maxLines = maxLines,
        glow = { glow.value },
    )
}
