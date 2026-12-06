package io.github.xerootg.zunelauncher.pictures

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.zIndex
import io.github.xerootg.zunelauncher.motion.ZuneMotion
import io.github.xerootg.zunelauncher.motion.rememberHold
import io.github.xerootg.zunelauncher.motion.zuneHold
import io.github.xerootg.zunelauncher.music.CroppedArt
import io.github.xerootg.zunelauncher.music.Place
import io.github.xerootg.zunelauncher.music.trackPlace
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.RoundGlyph
import io.github.xerootg.zunelauncher.ui.RoundSpec
import io.github.xerootg.zunelauncher.ui.RowText
import io.github.xerootg.zunelauncher.ui.Shaded
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.hangFrom
import io.github.xerootg.zunelauncher.ui.lightWash
import io.github.xerootg.zunelauncher.ui.zuneUnits
import kotlin.math.pow

// A tile's slot, and the photo window in it, two in from the slot's left and flush with its top,
// so neighbouring photos stand four apart and two from each screen edge.
const val TileWidth = 136f
const val TileHeight = 100f
private const val PhotoLeft = 2f
private const val PhotoWidth = 132f
private const val PhotoHeight = 96f

// The picture is fitted whole into a box of the window's proportions about 1.67 times its size,
// set 40 up and 40 left of the window and a little back, so the window shows a zoomed crop from
// about its middle.
private const val BoxWidth = 220f
private const val BoxHeight = 160f
private const val BoxShift = -40f
private val BoxScale = ZuneMotion.depthScale(40f)

// The text's clipped box in the slot, and where the count and the name hang from in it.
private const val TextLeft = 6f
private const val TextTop = 8f
private const val TextWidth = 127f
private const val TextHeight = 88f
private const val CountLeft = -1f
private const val CountTop = 2f
private const val NameTop = 68f

// Held: the frame one unit beyond the photo, and the soft highlight reaching 15 beyond it at 0.8.
private const val FrameUnits = 1f
private const val GlowReach = 15f
private const val GlowAlpha = 0.8f
private const val GlowSteps = 6

// Each ring's alpha, so that all of them laid over each other next to the photo come to GlowAlpha.
private val GlowStepAlpha = 1f - (1f - GlowAlpha).pow(1f / GlowSteps)

/** How bright the count and name rest, and held. */
private const val TextRest = 0.7f

/**
 * Enough to draw the zoomed crop sharply on a phone's screen while keeping a screenful of tiles in
 * the artwork cache: the window's height, which loads a preview a step below the box's own size.
 */
private const val LoadUnits = PhotoHeight

/** A tile's count, and its name: a short bold line. Both lie over the picture, so they carry a shadow. */
private val CountStyle = ZuneType.PictureCount.copy(shadow = Shaded)
private val NameStyle = ZuneType.Strong.copy(shadow = Shaded)

/**
 * One tile of a pictures grid, [TileWidth] by [TileHeight] units: a photo window showing a zoomed
 * crop of [artwork] under a light wash, and for a folder its [count] large in the upper left and
 * its [name] low down, the two together at 0.7. A single picture shows neither; a [video] shows a
 * small round play mark in the middle. Nothing changes at the first touch; held 18 frames, the
 * text comes to full brightness and a thin frame and a soft highlight snap on around the photo,
 * and all of it snaps off on release. [description] is what a screen reader hears; [namePlace]
 * learns where the name is, for the next page's header to grow from.
 */
@Composable
fun PictureTile(
    artwork: String?,
    description: String,
    modifier: Modifier = Modifier,
    count: Int? = null,
    name: String? = null,
    video: Boolean = false,
    namePlace: Place? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val hold = rememberHold(ZuneMotion.SocialHoldSelect, settle = 0)
    val photo = Modifier.offset(x = zuneUnits(PhotoLeft)).size(zuneUnits(PhotoWidth), zuneUnits(PhotoHeight))
    Box(
        modifier
            .size(zuneUnits(TileWidth), zuneUnits(TileHeight))
            // A held tile's highlight reaches over its neighbours rather than under them.
            .zIndex(if (hold.level > 0f) 1f else 0f)
            // The hold before the clearing: semantics gather from the inside out, so a clearing
            // modifier outside the click would drop its actions from a screen reader.
            .zuneHold(hold, onLongClick, onClick, onClickLabel = "open", onLongClickLabel = onLongClick?.let { "more" })
            .clearAndSetSemantics { contentDescription = description },
    ) {
        Box(
            photo.drawBehind {
                if (hold.level <= 0f) return@drawBehind
                // A soft glow: nested rectangles growing out from the photo, fainter as they go.
                val unit = size.width / PhotoWidth
                for (step in 1..GlowSteps) {
                    val out = GlowReach * unit * step / GlowSteps
                    drawRect(palette.text, Offset(-out, -out), Size(size.width + 2 * out, size.height + 2 * out), alpha = GlowStepAlpha)
                }
            }.background(palette.text.copy(alpha = 0.1f)).clipToBounds(),
        ) {
            CroppedArt(
                artwork,
                zuneUnits(BoxWidth),
                zuneUnits(BoxHeight),
                // Measured at its own size, not the window's, so the window shows a crop of it.
                Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).offset(zuneUnits(BoxShift), zuneUnits(BoxShift)).graphicsLayer {
                    scaleX = BoxScale
                    scaleY = BoxScale
                },
                placeholder = false,
                scale = ContentScale.Fit,
                loadSize = zuneUnits(LoadUnits),
            )
            Box(Modifier.size(zuneUnits(PhotoWidth), zuneUnits(PhotoHeight)).lightWash(palette.background))
            if (video) {
                Box(Modifier.align(Alignment.Center)) { RoundGlyph(ZuneIcon.Play, RoundSpec.Corner, palette.text, { 0f }) }
            }
        }
        // The frame, drawn over the photo's edge from just outside it.
        Box(
            photo.drawWithContent {
                drawContent()
                if (hold.level <= 0f) return@drawWithContent
                val w = FrameUnits * size.width / PhotoWidth
                drawRect(palette.text, Offset(-w / 2f, -w / 2f), Size(size.width + w, size.height + w), style = Stroke(w))
            },
        )
        if (count != null || name != null) {
            Box(
                Modifier.offset(zuneUnits(TextLeft), zuneUnits(TextTop)).size(zuneUnits(TextWidth), zuneUnits(TextHeight)).clipToBounds()
                    .graphicsLayer { alpha = if (hold.level > 0f) 1f else TextRest },
            ) {
                if (count != null) RowText("$count", CountStyle, palette.text, Modifier.offset(x = zuneUnits(CountLeft)).hangFrom(CountTop, CountStyle))
                if (name != null) RowText(name, NameStyle, palette.text, Modifier.padding(end = zuneUnits(4f)).hangFrom(NameTop, NameStyle).then(namePlace?.let { Modifier.trackPlace(it) } ?: Modifier))
            }
        }
    }
}
