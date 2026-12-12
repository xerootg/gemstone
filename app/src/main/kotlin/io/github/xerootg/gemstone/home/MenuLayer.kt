package io.github.xerootg.gemstone.home

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.util.lerp
import io.github.xerootg.gemstone.motion.units
import kotlin.math.roundToInt

/**
 * Places a screen-sized part of home's menu layer for [reveal]: scaled about the screen's left
 * middle, moved right and dimmed as it goes back, with [turn] adding the screen's turn for its
 * depth. Everything that belongs to the menu (its words and the strip's play button beside
 * them) takes this one placement, so they shrink, move and dim as one.
 */
internal fun Modifier.menuLayer(
    reveal: () -> Float,
    screenWidthPx: Float,
    turn: GraphicsLayerScope.(reveal: Float) -> Unit = {},
): Modifier = graphicsLayer {
    val r = reveal()
    placeMenu(r, screenWidthPx)
    turn(r)
}

/**
 * The menu layer's placement for [reveal]. The dimming goes onto each thing drawn rather than
 * through a picture of the layer: such a picture is only the layer's own size, and the menu's
 * window reaches past the screen's foot, so at the back it would be cut off well above the foot.
 * The menu's words, their lines and the play button do not overlap, and a glow shows only while
 * held, so dimming each of them looks the same as dimming the whole.
 */
internal fun GraphicsLayerScope.placeMenu(reveal: Float, screenWidthPx: Float) {
    transformOrigin = TransformOrigin(0f, 0.5f)
    val scale = HomeLayers.menuScale(reveal)
    scaleX = scale
    scaleY = scale
    translationX = units(HomeLayers.menuShift(reveal), screenWidthPx)
    alpha = lerp(1f, HomeLayers.BackAlpha, reveal)
    compositingStrategy = CompositingStrategy.ModulateAlpha
}

/**
 * The menu's scrolling window, for a scroller put after it: laid out [HomeLayers.menuViewport]
 * tall from its top, so shrunk at the back it still runs down past the foot of the screen,
 * while the node itself stays the size it is offered, so the layer still scales about the
 * screen's middle. Read while laying out, so the switch never composes the menu again.
 */
internal fun Modifier.menuViewport(reveal: () -> Float, screenHeightPx: Float): Modifier = layout { measurable, constraints ->
    val tall = HomeLayers.menuViewport(reveal(), screenHeightPx).roundToInt().coerceIn(0, Constraints.Infinity - 1)
    // As wide as it is offered, as a full-size menu is.
    val wide = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
    val placeable = measurable.measure(Constraints(minWidth = wide, maxWidth = constraints.maxWidth, minHeight = tall, maxHeight = tall))
    layout(placeable.width, constraints.constrainHeight(screenHeightPx.roundToInt())) { placeable.place(0, 0) }
}

/**
 * Blank space after the menu's last row, inside its scroller, as much as [menuViewport] grew
 * the window by, so how far the menu scrolls stays the same however tall the window is and the
 * menu never jumps as it goes back.
 */
internal fun Modifier.menuRunOut(reveal: () -> Float, screenHeightPx: Float): Modifier = layout { measurable, constraints ->
    val extra = (HomeLayers.menuViewport(reveal(), screenHeightPx) - screenHeightPx).roundToInt().coerceAtLeast(0)
    val placeable = measurable.measure(constraints.copy(minHeight = 0))
    layout(placeable.width, constraints.constrainHeight(placeable.height + extra)) { placeable.place(0, 0) }
}

/**
 * Where the menu's layer takes a touch while it is at the back, for a target put after it: as
 * wide as the node and, before its scale, the screen's height over the scale, centred on the
 * node, so once shrunk about the screen's middle it still runs from the screen's top to its foot.
 * The node itself stays the size it is offered, so the layer scales about the same point as the
 * menu's.
 */
internal fun Modifier.menuReach(reveal: () -> Float, screenHeightPx: Float): Modifier = layout { measurable, constraints ->
    val tall = HomeLayers.menuViewport(reveal(), screenHeightPx).roundToInt().coerceIn(0, Constraints.Infinity - 1)
    val wide = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
    val placeable = measurable.measure(Constraints.fixed(wide, tall))
    val height = constraints.constrainHeight(screenHeightPx.roundToInt())
    layout(placeable.width, height) { placeable.place(0, (height - tall) / 2) }
}
