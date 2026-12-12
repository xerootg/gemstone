package io.github.xerootg.gemstone.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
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
import io.github.xerootg.gemstone.motion.Settle
import io.github.xerootg.gemstone.motion.GemMotion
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

/** One laid-out item of a lazy list, as the bar reads it: its place in the list, top and height. */
class ListSpan(val index: Int, val offset: Int, val size: Int)

/**
 * How many items of a list of [total] are hidden above and below a view from [viewStart] to
 * [viewEnd], from the items laid out in it ([shown], in order). Items with no height (an empty
 * slot kept for its key) say nothing about how far along the view is, so they are left out of
 * both counts: [flat] holds the places of every such item seen so far, and the ends are measured
 * on the first and last shown items that have a height. Leaving them out rather than counting
 * them whole is what keeps the bar from stepping when one passes the edge of the view.
 *
 * An item is hidden only past the view's edges; one still inside the content padding is in view.
 * Item offsets count from where the content starts, so the view starts the padding before it
 * above zero.
 */
fun hiddenItems(shown: List<ListSpan>, total: Int, viewStart: Int, viewEnd: Int, flat: Set<Int>): Pair<Float, Float>? {
    val first = shown.firstOrNull { it.size > 0 } ?: return null
    val last = shown.lastOrNull { it.size > 0 } ?: return null
    val cutAbove = (viewStart - first.offset).coerceIn(0, first.size).toFloat() / first.size
    val above = first.index - flat.count { it < first.index } + cutAbove
    val cutBelow = (last.offset + last.size - viewEnd).coerceIn(0, last.size).toFloat() / last.size
    val below = (total - 1 - last.index) - flat.count { it > last.index && it < total } + cutBelow
    return above to below
}

/** The bar down the right edge of a lazy list while it scrolls; see [scrollBar]. */
fun Modifier.scrollBar(state: LazyListState): Modifier = composed {
    // The places of items seen with no height, forgotten when the list's length changes.
    val flat = remember(state) { FlatItems() }
    scrollBar({ state.isScrollInProgress }) {
        val info = state.layoutInfo
        val shown = info.visibleItemsInfo.map { ListSpan(it.index, it.offset, it.size) }
        // Noted before the ends are told apart, so empty slots at the very top are known by the
        // time the list moves off it.
        val flatSeen = flat.update(shown, info.totalItemsCount)
        if (!state.canScrollForward && !state.canScrollBackward) return@scrollBar null
        if (!state.canScrollBackward) return@scrollBar 0f
        if (!state.canScrollForward) return@scrollBar 1f
        val (above, below) = hiddenItems(shown, info.totalItemsCount, info.viewportStartOffset, info.viewportEndOffset, flatSeen)
            ?: return@scrollBar null
        listScrollFraction(above, below)
    }
}

/** The bar down the right edge of a lazy grid while it scrolls; see [scrollBar] and [hiddenTiles]. */
fun Modifier.scrollBar(state: LazyGridState): Modifier = scrollBar({ state.isScrollInProgress }) {
    val info = state.layoutInfo
    if (!state.canScrollForward && !state.canScrollBackward) return@scrollBar null
    if (!state.canScrollBackward) return@scrollBar 0f
    if (!state.canScrollForward) return@scrollBar 1f
    val shown = info.visibleItemsInfo.map { ListSpan(it.index, it.offset.y, it.size.height) }
    val (above, below) = hiddenTiles(shown, info.totalItemsCount, info.viewportStartOffset, info.viewportEndOffset)
        ?: return@scrollBar null
    listScrollFraction(above, below)
}

/**
 * How many tiles of a grid lie above and below its viewport, as [hiddenItems] counts a list's
 * items. Every tile of the row cut at the top is cut alike (they share its top), so the cut-off
 * part counts once for each of them, and likewise for the row cut at the foot; counting it for one
 * tile would make the bar jump each time a row leaves.
 */
fun hiddenTiles(shown: List<ListSpan>, total: Int, viewStart: Int, viewEnd: Int): Pair<Float, Float>? {
    val tiles = shown.filter { it.size > 0 }
    val first = tiles.firstOrNull() ?: return null
    val last = tiles.last()
    val cutAbove = (viewStart - first.offset).coerceIn(0, first.size).toFloat() / first.size
    val cutBelow = (last.offset + last.size - viewEnd).coerceIn(0, last.size).toFloat() / last.size
    val firstRow = tiles.count { it.offset == first.offset }
    val lastRow = tiles.count { it.offset == last.offset }
    val above = first.index + cutAbove * firstRow
    val below = (total - 1 - last.index) + cutBelow * lastRow
    return above to below
}

/** The places of a list's items seen with no height, kept while its length stays the same. */
private class FlatItems {
    private var total = -1
    private val seen = HashSet<Int>()

    fun update(shown: List<ListSpan>, count: Int): Set<Int> {
        if (count != total) {
            total = count
            seen.clear()
        }
        for (item in shown) if (item.size > 0) seen.remove(item.index) else seen.add(item.index)
        return seen
    }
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
    val unit = gemUnits(1f)
    val density = LocalDensity.current
    val underBar = WindowInsets.navigationBars.getBottom(density)
    val shown = remember { Animatable(0f) }
    // Read through the latest lambda, so a caller that swaps its scroll state is still followed;
    // and a stop that comes mid-fade turns the fade round at once rather than finishing it first.
    val movingNow by rememberUpdatedState(moving)
    LaunchedEffect(Unit) {
        snapshotFlow { movingNow() }.collectLatest { now ->
            if (now) {
                shown.animateTo(BarAlpha, tween(GemMotion.frames(28), easing = Settle.Standard))
            } else {
                shown.animateTo(0f, tween(GemMotion.frames(29), easing = Settle.Standard))
            }
        }
    }
    drawWithContent {
        drawContent()
        val alpha = shown.value
        val at = position()
        if (alpha <= 0f || at == null) return@drawWithContent
        val u = unit.toPx()
        // A view shorter than the bar gets a bar as long as its track, never one that runs past it.
        val track = size.height - underBar
        if (track <= 0f) return@drawWithContent
        val length = minOf(BarLength * u, track)
        val top = (track - length) * at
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
