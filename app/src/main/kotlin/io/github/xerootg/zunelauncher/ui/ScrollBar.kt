package io.github.xerootg.zunelauncher.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import io.github.xerootg.zunelauncher.motion.Settle
import io.github.xerootg.zunelauncher.motion.ZuneMotion
import kotlinx.coroutines.flow.collectLatest

// The bar, in units: how far in from the list's left edge, how wide and how long.
private const val BarLeft = 264f
private const val BarWidth = 4f
private const val BarLength = 107f

/** How bright the bar is while the list moves. */
private const val BarAlpha = 0.3f

/** The share of the bar's length over which each end fades in. */
private const val BarFeather = 0.15f

/**
 * Where a lazy list's bar stands along its track, 0 at the top and 1 at the foot. [above] is
 * how many items have scrolled out of view at the top and [below] how many are still to come
 * under it, each counting the cut-off part of a partly shown item as a fraction of that item.
 * The bar's place is the share of the hidden items that lies above. Items differ in height (a
 * heading, then tall rows) and a lazy list only knows the ones in view, but each partial item is
 * measured against itself, so moving on only ever adds above and takes away below: the bar never
 * steps back whatever the heights, and it reaches each end exactly.
 */
fun listScrollFraction(above: Float, below: Float): Float {
    val hidden = above.coerceAtLeast(0f) + below.coerceAtLeast(0f)
    return if (hidden <= 0f) 0f else (above.coerceAtLeast(0f) / hidden)
}

/** The bar down the right edge of a lazy list while it scrolls; see [scrollBar]. */
fun Modifier.scrollBar(state: LazyListState): Modifier = scrollBar({ state.isScrollInProgress }) {
    if (!state.canScrollForward && !state.canScrollBackward) return@scrollBar null
    if (!state.canScrollBackward) return@scrollBar 0f
    if (!state.canScrollForward) return@scrollBar 1f
    val info = state.layoutInfo
    // Items with no height (an empty slot kept for its key) say nothing about how far along
    // the view is, so the ends are measured on the first and last items that have one.
    val first = info.visibleItemsInfo.firstOrNull { it.size > 0 } ?: return@scrollBar null
    val last = info.visibleItemsInfo.lastOrNull { it.size > 0 } ?: return@scrollBar null
    // An item is hidden only past the viewport's edges; one still inside the content padding is
    // in view. Item offsets count from where the content starts, so the viewport starts the
    // padding before it above zero.
    val cutAbove = (info.viewportStartOffset - first.offset).coerceIn(0, first.size).toFloat() / first.size
    val above = first.index + cutAbove
    val cutBelow = (last.offset + last.size - info.viewportEndOffset).coerceIn(0, last.size).toFloat() / last.size
    val below = (info.totalItemsCount - 1 - last.index) + cutBelow
    listScrollFraction(above, below)
}

/** The bar down the right edge of a scrolling column while it scrolls; see [scrollBar]. */
fun Modifier.scrollBar(state: ScrollState): Modifier = scrollBar({ state.isScrollInProgress }) {
    if (state.maxValue <= 0) null else state.value.toFloat() / state.maxValue
}

/**
 * A thin bar at the right edge of a scrolling area that shows where in it the view is. It fades
 * up while the area is [moving] and away once it stops; [position] is 0..1 down the track, or
 * null when everything fits and there is nowhere to scroll. Its ends are feathered. Lists with
 * the alphabet index down that edge leave it off, as the index already tells where they are.
 * The track stops above the navigation bar, which the lists here run under, so the bar's foot
 * at the end of a list is not hidden behind it.
 */
private fun Modifier.scrollBar(moving: () -> Boolean, position: () -> Float?): Modifier = composed {
    val palette = LocalPalette.current
    val unit = zuneUnits(1f)
    val density = LocalDensity.current
    val underBar = WindowInsets.navigationBars.getBottom(density)
    val shown = remember { Animatable(0f) }
    // Read through the latest lambda, so a caller that swaps its scroll state is still followed;
    // and a stop that comes mid-fade turns the fade round at once rather than finishing it first.
    val movingNow by rememberUpdatedState(moving)
    LaunchedEffect(Unit) {
        snapshotFlow { movingNow() }.collectLatest { now ->
            if (now) {
                shown.animateTo(BarAlpha, tween(ZuneMotion.frames(28), easing = Settle.Standard))
            } else {
                shown.animateTo(0f, tween(ZuneMotion.frames(29), easing = Settle.Standard))
            }
        }
    }
    drawWithContent {
        drawContent()
        val alpha = shown.value
        val at = position()
        if (alpha <= 0f || at == null) return@drawWithContent
        val u = unit.toPx()
        val length = BarLength * u
        val top = (size.height - underBar - length).coerceAtLeast(0f) * at
        drawRect(
            Brush.verticalGradient(
                0f to palette.text.copy(alpha = 0f),
                BarFeather to palette.text,
                (1f - BarFeather) to palette.text,
                1f to palette.text.copy(alpha = 0f),
                startY = top,
                endY = top + length,
            ),
            topLeft = Offset(BarLeft * u, top),
            size = Size(BarWidth * u, length),
            alpha = alpha,
        )
    }
}
