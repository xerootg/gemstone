package io.github.xerootg.zunelauncher.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import io.github.xerootg.zunelauncher.motion.ZuneMotion

/**
 * A full-width action row, 64 units tall unless [height] says otherwise (a row that acts on a
 * whole list is 72): a round icon at the left edge and a bold label after it. Pressed, the icon and its halo light and the label gains a soft glow, all at the touch,
 * and they fade over seven frames on release. Disabled, the whole row stands at 0.4.
 */
@Composable
fun ZuneWideButton(icon: ZuneIcon, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, height: Float = 64f, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val glow = remember { Animatable(0f) }
    LaunchedEffect(pressed) {
        if (pressed) glow.snapTo(1f) else glow.animateTo(0f, tween(ZuneMotion.frames(7), easing = LinearEasing))
    }
    val dim = if (enabled) 1f else 0.4f
    Box(
        modifier
            .fillMaxWidth()
            .height(zuneUnits(height))
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
    ) {
        // The icon stands 2 units above the row's middle, its ring clear of the row's foot.
        Box(Modifier.padding(start = zuneUnits(4f)).offset(y = zuneUnits(-2f)).size(zuneUnits(64f)), contentAlignment = Alignment.Center) {
            RoundGlyph(icon, RoundSpec.Wide, palette.text, { glow.value }, dim, dim)
        }
        val style = ZuneType.Strong.copy(color = palette.text.copy(alpha = dim)).onCanvas()
        val at = Modifier.padding(start = zuneUnits(72f)).hangFrom(20f, ZuneType.Strong)
        BasicText(label, at, style, maxLines = 1)
        // The glow is a blurred copy faded while drawing, so the fade does not recompose the row.
        BasicText(
            label,
            at.graphicsLayer { alpha = glow.value },
            style.copy(shadow = Shadow(palette.text.copy(alpha = 0.8f), blurRadius = 24f)),
            maxLines = 1,
        )
    }
}
