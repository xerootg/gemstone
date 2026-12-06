package io.github.xerootg.zunelauncher.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import io.github.xerootg.zunelauncher.motion.ZuneMotion

/**
 * Words that act on a tap and glow while pressed: two blurred copies light at the touch and die
 * away over eight frames after. [touch] shapes the area that takes the tap, around the words at
 * its top left, where the words alone would be too small a target; [modifier] is the words'.
 */
@Composable
fun PressText(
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
