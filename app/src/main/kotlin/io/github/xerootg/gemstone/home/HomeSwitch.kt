package io.github.xerootg.gemstone.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.util.lerp
import io.github.xerootg.gemstone.motion.GemRelease
import io.github.xerootg.gemstone.motion.LocalTilt
import io.github.xerootg.gemstone.motion.gemContent
import io.github.xerootg.gemstone.motion.gemStrip
import io.github.xerootg.gemstone.motion.turnInDepth
import io.github.xerootg.gemstone.ui.gemFlingSpeed
import kotlinx.coroutines.launch

// How far behind the glass the layer at the back sits, in units, so it separates a little from
// the one in front as the screen turns. The layers are shrunk to fit beside each other, not by
// distance, so their size says nothing about depth. The menu at the back slides about 6 units at
// the full turn. The quick list at the back sits against the left edge, its rows only about 5
// units in, so it sits shallower and slides about 2 units, never past the edge.
private const val MenuBackDepth = 80f
private const val QuickListBackDepth = 25f

// The depth of each layer for a reveal of 0..1; the layer in front is at the glass.
private fun quickListDepth(reveal: Float) = lerp(QuickListBackDepth, 0f, reveal)
private fun menuDepth(reveal: Float) = lerp(0f, MenuBackDepth, reveal)

/**
 * Home's two layers and the switch between them: the quick list, the menu, and the strip's play
 * button, which belongs to the menu's layer. A sideways drag moves the switch, and whichever
 * layer is at the back brings itself forward wherever it is drawn: the quick list's strip, or
 * the menu's words and play button.
 *
 * [quickList] is given the modifier that places it; [menu] the modifier that moves and places it
 * and the screen's height in pixels; [playButton] is drawn inside the menu's layer and given null
 * while the menu is in front, when it plays, or else what a tap on it does instead: bring the
 * menu forward.
 */
@Composable
internal fun HomeSwitch(
    state: HomeState,
    quickList: @Composable (place: Modifier) -> Unit,
    menu: @Composable (layer: Modifier, screenHeightPx: Float) -> Unit,
    playButton: @Composable (bringForward: (() -> Unit)?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val tilt = LocalTilt.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        val stripWidth = maxWidth * (52f / 272f)
        val fling = gemFlingSpeed()
        val drag = rememberDraggableState { delta ->
            scope.launch { state.reveal.snapTo((state.reveal.value + delta / (widthPx * 0.7f)).coerceIn(0f, 1f)) }
        }
        // Past halfway the quick list is in front, and everything the menu draws behind it, its
        // words and the strip's play button, brings it forward.
        val menuInFront by remember { derivedStateOf { state.reveal.value < 0.5f } }
        Box(
            Modifier.fillMaxSize().draggable(
                state = drag,
                orientation = Orientation.Horizontal,
                // The launcher's release rule: a flick goes its way, a slower release to the nearer side.
                onDragStopped = { velocity ->
                    if (GemRelease.target(state.reveal.value, velocity, fling).coerceIn(0, 1) == 1) state.open() else state.close()
                },
            ),
        ) {
            // The quick list's window fades in at its top edge while it is at the back. The fade is
            // drawn over the whole screen, not the list's own layer: that layer is the list's
            // unscaled height, several screens tall at the back, far too large to draw apart.
            Box(
                Modifier
                    .fillMaxSize()
                    // Full size here, so the screen's own turn pivots where the menu's does.
                    .gemStrip()
                    .quickListWindow({ state.reveal.value }, widthPx),
            ) {
                quickList(
                    Modifier.quickListPlace({ state.reveal.value }, widthPx, heightPx) { r ->
                        turnInDepth(tilt, quickListDepth(r), widthPx)
                    },
                )
            }
            // The menu's step back is inside its move, so while it waits hidden on a return its
            // input block follows where it is drawn, not the quick list beside it.
            val menuLayer = Modifier.menuLayer({ state.reveal.value }, widthPx) { r -> turnInDepth(tilt, menuDepth(r), widthPx) }
            menu(Modifier.gemContent(inner = menuLayer).padding(start = stripWidth), heightPx)
            // Whichever layer is in the background brings itself forward. The strip and the menu's
            // words do not wait on home's move: a layer at the back is always there to bring
            // forward. The play button is drawn in the menu's move, so it is hidden with it.
            val quiet = remember { MutableInteractionSource() }
            val bringMenuForward: () -> Unit = remember(state, scope) { { scope.launch { state.close() } } }
            if (menuInFront) {
                Box(
                    Modifier
                        .graphicsLayer { turnInDepth(tilt, quickListDepth(state.reveal.value), widthPx) }
                        .fillMaxHeight().width(stripWidth)
                        .clickable(quiet, indication = null) { scope.launch { state.open() } },
                )
            } else {
                // The menu's words, placed as the menu places them, from the screen's top to its
                // foot, so part way through the switch it is wherever the words are drawn. It starts
                // where the words do, past the strip's cell, so it covers nothing of the quick list
                // beside it: at rest that cell overlaps the end of the list's rows, and only the play
                // button drawn there brings the menu forward from it.
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(menuLayer)
                        .padding(start = stripWidth)
                        .menuReach({ state.reveal.value }, heightPx)
                        .clickable(quiet, indication = null, onClick = bringMenuForward),
                )
            }
            // The strip's play button is part of the menu's layer, level with its first word as
            // the menu scrolls, and goes back with it. Drawn over the strip and the quick list, so
            // in front it plays and at the back a tap on it brings the menu forward. The layer is
            // the screen's size, so it scales about the same point as the menu does; while hidden
            // its input block covers only the button.
            Box(Modifier.fillMaxSize().gemContent(inner = menuLayer)) {
                playButton(if (menuInFront) null else bringMenuForward)
            }
        }
    }
}
