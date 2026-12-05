package io.github.xerootg.zunelauncher.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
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
 * Where a lazy list's bar stands along its track, 0 at the top and 1 at the foot, from the
 * first item in view ([first], and [firstShown], how much of it has scrolled out of view), how
 * many items the view holds, as a fraction, and how many there are. Items are taken as equally
 * tall, which a lazy list cannot do better than without laying out every item. [visible] is the
 * view's height in items rather than a count of the rows touching it, which changes by one as
 * a row slips out and would make the bar step back while the list moves on.
 */
fun listScrollFraction(first: Int, firstShown: Float, visible: Float, total: Int, atEnd: Boolean): Float {
    if (atEnd) return 1f
    val travel = (total - visible).coerceAtLeast(1f)
    return ((first + firstShown) / travel).coerceIn(0f, 1f)
}

/** The bar down the right edge of a lazy list while it scrolls; see [scrollBar]. */
fun Modifier.scrollBar(state: LazyListState): Modifier = scrollBar({ state.isScrollInProgress }) {
    if (!state.canScrollForward && !state.canScrollBackward) return@scrollBar null
    val info = state.layoutInfo
    val firstItem = info.visibleItemsInfo.firstOrNull() ?: return@scrollBar null
    if (firstItem.size <= 0) return@scrollBar null
    val shown = state.firstVisibleItemScrollOffset.toFloat() / firstItem.size
    val holds = (info.viewportEndOffset - info.viewportStartOffset).toFloat() / firstItem.size
    listScrollFraction(state.firstVisibleItemIndex, shown, holds, info.totalItemsCount, !state.canScrollForward)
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
 */
private fun Modifier.scrollBar(moving: () -> Boolean, position: () -> Float?): Modifier = composed {
    val palette = LocalPalette.current
    val unit = zuneUnits(1f)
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
        val top = (size.height - length).coerceAtLeast(0f) * at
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
