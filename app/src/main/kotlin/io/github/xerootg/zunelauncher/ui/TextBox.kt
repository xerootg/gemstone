package io.github.xerootg.zunelauncher.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.xerootg.zunelauncher.motion.ZuneMotion

/**
 * A box to type into: a rounded box in the text colour at 0.4, inset 8 units from each side,
 * with the text 8 units inside it. At the touch it brightens and what is typed gains a soft
 * glow; both settle back over eight frames. It wraps onto as many lines as it needs, and the enter key starts a new line: it
 * never acts on what was typed, so nothing is sent by a stray press of enter.
 */
@Composable
fun ZuneTextBox(
    value: String,
    onValueChange: (String) -> Unit,
    prompt: String,
    modifier: Modifier = Modifier,
    minLines: Int = 3,
) {
    val palette = LocalPalette.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val glow = remember { Animatable(0f) }
    LaunchedEffect(pressed) {
        if (pressed) glow.snapTo(1f) else glow.animateTo(0f, tween(ZuneMotion.frames(8), easing = LinearEasing))
    }
    val lit by remember { derivedStateOf { glow.value > 0f } }
    val style = ZuneType.Entry.copy(color = palette.text)
    val corner = zuneUnits(6f)
    val inset = zuneUnits(8f)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        textStyle = style,
        cursorBrush = SolidColor(palette.accent),
        minLines = minLines,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Default),
        interactionSource = source,
        modifier = modifier.fillMaxWidth().padding(horizontal = inset),
        decorationBox = { field ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        drawRoundRect(
                            palette.text.copy(alpha = 0.4f + 0.4f * glow.value),
                            cornerRadius = CornerRadius(corner.toPx()),
                        )
                    }
                    .padding(inset),
            ) {
                if (value.isEmpty()) ZuneText(prompt, ZuneType.Entry, color = palette.text.copy(alpha = 0.6f), maxLines = minLines)
                // A blurred copy of the text under the field, faded while drawing so a press does
                // not recompose the box; it lines up because it has the same style and width.
                if (lit && value.isNotEmpty()) {
                    BasicText(
                        value,
                        Modifier.fillMaxWidth().graphicsLayer { alpha = glow.value },
                        style.copy(shadow = Shadow(palette.text.copy(alpha = 0.8f), blurRadius = 24f)),
                    )
                }
                field()
            }
        },
    )
}

/** A faint line across the page, 256 units long and 8 in, feathered at both ends. */
@Composable
fun Hairline(modifier: Modifier = Modifier) {
    val color = LocalPalette.current.text
    Canvas(modifier.padding(start = zuneUnits(8f)).width(zuneUnits(256f)).height(1.dp)) {
        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, color.copy(alpha = 0.4f), color.copy(alpha = 0.4f), Color.Transparent)))
    }
}
