package io.github.xerootg.gemstone.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import io.github.xerootg.gemstone.motion.GemMotion
import io.github.xerootg.gemstone.motion.rememberHold

/**
 * One kind of letter marker, in units: the slot it takes in its list, the outlined square
 * inside that slot, the letter's clipped box inside the square and the letter's size, and how
 * wide the soft highlight of a held marker is.
 */
class MarkerShape(
    val slotWidth: Float,
    val slotHeight: Float,
    val square: Float,
    val squareX: Float,
    val squareY: Float,
    val letterSize: TextUnit,
    val letterX: Float,
    val letterY: Float,
    val letterWidth: Float,
    val letterHeight: Float,
    val highlight: Float,
) {
    companion object {
        /** In a list of rows: as tall as a row, so a marker does not break the list's rhythm. */
        val Row = MarkerShape(72f, 64f, 56f, 8f, 4f, 44.sp, 10f, 18f, 44f, 36f, 86f)

        /**
         * In a list of 128-unit picture rows: a slot as tall as a row, the square at the lower
         * right of the picture column, its right edge on the pictures' and 5 units above the next.
         */
        val Picture = MarkerShape(132f, 132f, 64f, 63f, 63f, 48.sp, 18f, 22f, 44f, 40f, 94f)

        /** One tile of a grid of covers, with the square where a cover would sit; units of a 91-unit tile. */
        val Grid = MarkerShape(91f, 91f, 74f, 8f, 0f, 48.sp, 17f, 30f, 55f, 42f, 104f)

        /** One tile of the letter picker, four to a row. */
        val Picker = MarkerShape(64f, 64f, 60f, 0f, 0f, 42.sp, 6f, 24f, 50f, 34f, 90f)
    }
}

/** How thick the outline is, in units. */
private const val FrameWidth = 2f

/** How wide a held marker's letter glows, in units, so it spreads with the marker's size. */
private const val GlowBlur = 6f

/** The letter sits slightly behind its frame. */
private val LetterScale = GemMotion.depthScale(20f)

/**
 * The marker that heads a letter group: a hollow square outlined faintly, with the letter in
 * its lower left, clipped at its box rather than centred. [unit] is the size of one of the
 * shape's units; a grid passes its tile over 91. A marker with nothing filed under it
 * ([active] false) is fainter and does not answer touches.
 *
 * [backed] fills the square faintly with the background, for a marker that floats over a list
 * so the rows under it do not show through its letter. [onClickLabel] tells a screen reader
 * what a tap does. A [silent] marker is only a picture to a screen reader: one that rides beside
 * the finger repeats the index it points at, and is not a place in the list to jump to.
 *
 * Held, a marker that can be tapped lights up after a moment: the outline goes to full, the
 * letter glows and a soft highlight shows around the square. Released, all of it goes at once.
 */
@Composable
fun LetterMarker(
    letter: String,
    shape: MarkerShape,
    modifier: Modifier = Modifier,
    unit: Dp = gemUnits(1f),
    active: Boolean = true,
    backed: Boolean = false,
    silent: Boolean = false,
    onClickLabel: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val palette = LocalPalette.current
    val hold = rememberHold(select = GemMotion.MarkerHold, settle = 0)
    val lit by remember(hold) { derivedStateOf { hold.level > 0f } }
    // A plain click rather than gemHold: a marker with nothing under it must not answer at all.
    // A marker that only heads its group is a heading to a screen reader, so it can jump by them.
    val tap = when {
        onClick != null -> Modifier.clickable(hold.source, indication = null, enabled = active, onClickLabel = onClickLabel, onClick = onClick)
        silent -> Modifier.clearAndSetSemantics {}
        else -> Modifier.semantics { heading() }
    }
    Box(
        modifier
            .size(unit * shape.slotWidth, unit * shape.slotHeight)
            .then(tap)
            .drawBehind {
                if (!lit) return@drawBehind
                // A little up and left of the square's centre, as light from above would fall.
                val u = unit.toPx()
                val radius = shape.highlight * u / 2f
                val centre = Offset((shape.squareX + shape.square / 2f - 2f) * u, (shape.squareY + shape.square / 2f - 2f) * u)
                drawCircle(Brush.radialGradient(listOf(palette.text.copy(alpha = 0.3f), palette.text.copy(alpha = 0f)), centre, radius), radius, centre)
            },
    ) {
        Box(
            Modifier
                .offset(unit * shape.squareX, unit * shape.squareY)
                .size(unit * shape.square)
                .drawBehind {
                    if (backed) drawRect(palette.background.copy(alpha = 0.85f))
                    val stroke = FrameWidth * unit.toPx()
                    val alpha = when {
                        !active -> 0.2f
                        lit -> 1f
                        else -> 0.4f
                    }
                    drawRect(
                        palette.text.copy(alpha = alpha),
                        topLeft = Offset(stroke / 2f, stroke / 2f),
                        size = Size(size.width - stroke, size.height - stroke),
                        style = Stroke(stroke),
                    )
                },
        ) {
            // The letter's ramp size is turned into units of the frame by the same rule as all
            // type, so a grid tile's smaller unit shrinks it with its square. It hangs from the
            // top of its clipped box by its baseline, as a line of type hangs from its line box,
            // so a tall or deep glyph is cut at the box's foot.
            val em = shape.letterSize.value * TypeRule.UnitsPerSp
            val letterSize = with(LocalDensity.current) { (unit * em).toSp() }
            val style = GemType.Marker.copy(fontSize = letterSize, color = palette.text.copy(alpha = if (active) 1f else 0.25f)).onCanvas()
            val baseline = TypeRule.baselineBelow(0f, shape.letterSize.value, LocalGemFace.current.ascent(GemType.Marker.fontWeight))
            val hang = Modifier.baselineAtPx { (unit * baseline).toPx() }
            val blur = with(LocalDensity.current) { (unit * GlowBlur).toPx() }
            Box(
                Modifier
                    .offset(unit * shape.letterX, unit * shape.letterY)
                    .size(unit * shape.letterWidth, unit * shape.letterHeight)
                    .clipToBounds()
                    .graphicsLayer {
                        scaleX = LetterScale
                        scaleY = LetterScale
                    },
            ) {
                BasicText(letter, hang, style = style, maxLines = 1, softWrap = false)
                if (lit) {
                    // The glow is a second copy of the letter; a screen reader should hear it once.
                    BasicText(
                        letter,
                        hang.clearAndSetSemantics {},
                        style = style.copy(shadow = Shadow(palette.text.copy(alpha = 0.8f), blurRadius = blur)),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
