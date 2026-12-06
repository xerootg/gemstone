package io.github.xerootg.zunelauncher.ui

import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// The panel's accent line and the shade under it, in units of a 272-unit width, and how dark
// the shade is at the edge.
private const val PanelLine = 3f
private const val PanelShade = 12f
private const val PanelShadeAlpha = 0.2f

/**
 * The face of a light panel over the page, a context menu or a confirmation: the text colour of
 * [palette] at 0.9, so the page shows through faintly, a thin accent line along its top edge
 * feathered at both ends, and a faint shade just under that edge, as if the panel's lip stood
 * over it. Sized from the panel's own width, which is the screen's.
 */
fun Modifier.lightPanel(palette: ZunePalette): Modifier = background(palette.text.copy(alpha = 0.9f)).drawBehind {
    val unit = size.width / 272f
    drawRect(
        Brush.verticalGradient(listOf(Color.Black.copy(alpha = PanelShadeAlpha), Color.Transparent), endY = PanelShade * unit),
        size = size.copy(height = minOf(size.height, PanelShade * unit)),
    )
    drawRect(
        Brush.horizontalGradient(listOf(Color.Transparent, palette.accentOnText, palette.accentOnText, Color.Transparent)),
        size = size.copy(height = PanelLine * unit),
    )
}

/**
 * A light wash of the page's [colour] over a picture, a little deeper at the top than at the
 * foot, so the picture shows through; the text on it carries its own shadow for contrast.
 */
fun Modifier.lightWash(colour: Color): Modifier = background(
    Brush.verticalGradient(0f to colour.copy(alpha = WashTop), 1f to colour.copy(alpha = WashFoot)),
)

private const val WashTop = 0.25f
private const val WashFoot = 0.1f
