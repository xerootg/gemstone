package io.github.xerootg.gemstone.motion

import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize

/**
 * While [blocking], swallows exactly the touches the content after this would take, wherever that
 * content is drawn, and no others. A part's box is often larger than what it draws (a button
 * placed in a screen-sized layer so it scales about the screen's middle, a list padded in from
 * the edge) and sometimes smaller (a scrolling window that runs past its node once shrunk); either
 * way a touch is judged by what is under it, through every transform the part is drawn with, as
 * it would be if the part were shown. A touch on a blank part of the box goes on to whatever lies
 * beneath, as a touch beside the part does.
 *
 * It works by where the layout system looks for touches. The block is put on a step of the part's
 * layout that has no size of its own, so a touch is never on it, yet that step holds everything
 * after it, and the block asks to see the touches that land on what it holds outside its own
 * bounds. So the block hears a touch only when the content under it takes it, and swallows it
 * before the content does. The empty step sits far off the screen, so the finger-sized slack the
 * layout system gives small targets never reaches anything on it; the content is placed back
 * exactly where it would have been.
 *
 * This leans on two things Compose's hit testing does today, worth checking on a Compose upgrade
 * (HiddenInputTest fails if either changes): it still walks into a node's children placed outside
 * the node's bounds when no layer clips them, and a pointer input node that returns true from
 * interceptOutOfBoundsChildEvents is handed the touches those children take there.
 */
internal fun Modifier.ignoreInputWhereDrawn(blocking: () -> Boolean): Modifier = composed {
    val fit = remember { ContentFit() }
    val latest = rememberUpdatedState(blocking)
    then(KeepSizeElement(fit)).then(BlockElement(latest)).then(NoBoundsElement(fit))
}

/** How far off the screen the empty step sits, in pixels. */
private const val Far = 100_000

/**
 * What passes between the two steps while the part is measured: the room the part was offered,
 * handed in to the content, and the content's measured size, handed back out.
 */
private class ContentFit {
    var offered = Constraints()
    var size = IntSize.Zero
}

/** The outer step: the part keeps the content's size and place, whatever the empty step reports. */
private data class KeepSizeElement(val fit: ContentFit) : ModifierNodeElement<KeepSizeNode>() {
    override fun create() = KeepSizeNode(fit)

    override fun update(node: KeepSizeNode) {
        node.fit = fit
    }
}

private class KeepSizeNode(var fit: ContentFit) : Modifier.Node(), LayoutModifierNode {
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        // The empty step is offered no minimum, so its lack of size is taken as it is rather than
        // stretched and centred; the content still gets the room the part was offered.
        fit.offered = constraints
        val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
        return layout(fit.size.width, fit.size.height) { placeable.place(-Far, -Far) }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) = measurable.minIntrinsicWidth(height)
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) = measurable.maxIntrinsicWidth(height)
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) = measurable.minIntrinsicHeight(width)
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) = measurable.maxIntrinsicHeight(width)
}

/**
 * The empty step: it measures the content with the room the part was offered, reports no size,
 * and places the content back where the part stands.
 */
private data class NoBoundsElement(val fit: ContentFit) : ModifierNodeElement<NoBoundsNode>() {
    override fun create() = NoBoundsNode(fit)

    override fun update(node: NoBoundsNode) {
        node.fit = fit
    }
}

private class NoBoundsNode(var fit: ContentFit) : Modifier.Node(), LayoutModifierNode {
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(fit.offered)
        fit.size = IntSize(placeable.width, placeable.height)
        return layout(0, 0) { placeable.place(Far, Far) }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) = measurable.minIntrinsicWidth(height)
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) = measurable.maxIntrinsicWidth(height)
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) = measurable.minIntrinsicHeight(width)
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) = measurable.maxIntrinsicHeight(width)
}

/** The block itself, on the empty step. */
private data class BlockElement(val blocking: State<() -> Boolean>) : ModifierNodeElement<BlockNode>() {
    override fun create() = BlockNode(blocking)

    override fun update(node: BlockNode) {
        node.blocking = blocking
    }
}

private class BlockNode(var blocking: State<() -> Boolean>) : Modifier.Node(), PointerInputModifierNode {
    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        // First in, before anything it holds sees the touch.
        if (pass == PointerEventPass.Initial && blocking.value()) pointerEvent.changes.forEach { it.consume() }
    }

    override fun onCancelPointerInput() = Unit

    override fun interceptOutOfBoundsChildEvents() = true
}
