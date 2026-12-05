package io.github.xerootg.zunelauncher.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.util.lerp
import io.github.xerootg.zunelauncher.motion.HoldState

/** How wide a held name's glow spreads, in units. */
private const val GlowBlur = 6f

/**
 * One line of row text. Names are not cut short with an ellipsis: they run on to the edge of
 * the list and are clipped there. A held row's name glows by [glow], 0..1, spread [glowBlur]
 * units wide.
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
    glowBlur: Float = GlowBlur,
    glow: (() -> Float)? = null,
) {
    val plain = style.copy(color = color)
    if (glow == null) return TypeText(text, plain, modifier, maxLines)
    val lit by remember(glow) { derivedStateOf { glow() > 0f } }
    val blur = with(LocalDensity.current) { zuneUnits(glowBlur).toPx() }
    Box(modifier) {
        TypeText(text, plain, Modifier, maxLines)
        if (lit) {
            TypeText(
                text,
                plain.copy(shadow = Shadow(color.copy(alpha = 0.8f), blurRadius = blur)),
                // The glow is only light: the plain copy is the one a screen reader hears.
                Modifier.graphicsLayer { alpha = glow() }.clearAndSetSemantics {},
                maxLines,
            )
        }
    }
}

/** A row's second lines: faint at rest, up to [held] while the row is held. Applied while drawing. */
fun Modifier.brightenWith(hold: HoldState, held: Float = 1f): Modifier = graphicsLayer { alpha = lerp(0.6f, held, hold.level) }
