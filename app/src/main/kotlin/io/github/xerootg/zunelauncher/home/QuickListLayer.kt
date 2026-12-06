package io.github.xerootg.zunelauncher.home

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.util.lerp
import io.github.xerootg.zunelauncher.motion.canvasPx
import io.github.xerootg.zunelauncher.motion.units

/**
 * The window home's quick list is seen through: dimmed while it is at the back, its top edge
 * fading in over [HomeLayers.FadeUnits]. It is drawn apart while the list is anywhere but in
 * front, so the fade takes from the list alone, and is the size of the node it is put on: the
 * screen. It never changes how anything inside it is measured.
 */
internal fun Modifier.quickListWindow(reveal: () -> Float, screenWidthPx: Float): Modifier =
    graphicsLayer {
        val r = reveal()
        compositingStrategy = if (r < 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
        alpha = lerp(0.6f, 1f, r)
    }.drawWithContent {
        drawContent()
        val r = reveal()
        if (r >= 1f) return@drawWithContent
        val top = HomeLayers.quickTop(r, size.height)
        val fade = canvasPx(HomeLayers.FadeUnits, screenWidthPx)
        drawRect(
            Brush.verticalGradient(0f to Color.Black.copy(alpha = r), 1f to Color.Black, startY = top, endY = top + fade),
            topLeft = Offset(0f, top),
            size = Size(size.width, fade),
            blendMode = BlendMode.DstIn,
        )
    }

/**
 * Lays the quick list out as wide as its rows and as tall as it must be for its scaled window to
 * reach the foot of a screen [screenWidthPx] by [screenHeightPx], whatever the reveal, then scales
 * and places it for [reveal]. [turn] adds the screen's turn for the list's depth.
 *
 * The list is measured from the screen's size alone (see [HomeLayers.quickConstraints]), so the
 * room offered around it, bounded or not, never reaches its measurement.
 */
internal fun Modifier.quickListPlace(
    reveal: () -> Float,
    screenWidthPx: Float,
    screenHeightPx: Float,
    turn: GraphicsLayerScope.(reveal: Float) -> Unit = {},
): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(HomeLayers.quickConstraints(reveal(), screenWidthPx, screenHeightPx))
        // As large as it is offered, so it covers the screen; its own size where that is unbounded.
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else placeable.width
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else placeable.height
        layout(width, height) { placeable.place(0, 0) }
    }.graphicsLayer {
        val r = reveal()
        transformOrigin = TransformOrigin(0f, 0f)
        val scale = HomeLayers.quickScale(r)
        scaleX = scale
        scaleY = scale
        translationX = units(HomeLayers.quickLeft(r), screenWidthPx)
        translationY = HomeLayers.quickTop(r, screenHeightPx)
        turn(r)
    }
