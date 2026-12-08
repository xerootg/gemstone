package io.github.xerootg.gemstone.ui

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.DragScope
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.util.lerp
import io.github.xerootg.gemstone.motion.Away
import io.github.xerootg.gemstone.motion.GemMotion
import io.github.xerootg.gemstone.motion.Move
import io.github.xerootg.gemstone.motion.Moves
import io.github.xerootg.gemstone.motion.Settle
import io.github.xerootg.gemstone.motion.gemMotion
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** The strip waits while the page comes in, then grows into place from below and to the right. */
private val StripMoves = Moves(
    enterForward = Move(Away(x = 100f, y = 95f, scale = 0.2f), Settle.Standard, delay = 13, frames = 16),
    exitBack = Move(Away(y = 10f, z = 400f), Settle(70), frames = 11),
)

/**
 * The messaging page's strip: it starts much further down and takes longer to grow into place,
 * and coming back to the page it simply appears once the return is over.
 */
val SocialStripMoves = Moves(
    enterForward = Move(Away(x = 87f, y = 175f, scale = 0.2f), Settle.Standard, delay = 13, frames = 26),
    enterBack = Move.AtEnd,
    exitBack = Move(Away(y = 10f, z = 400f), Settle(70), frames = 11),
)

/**
 * Twist navigation: a strip of section names above swipeable pages. The current name sits at
 * the left edge in full colour and every other follows it to the right in order, dimmed, going
 * round past the last to the first; [caption] is one small line tucked under them that moves
 * with them. The sections loop: swiping on past the last comes to the first, and back past the
 * first comes to the last. The names can be dragged sideways too, and a tapped name is reached
 * the shortest way round. Changing section does not slide whole pages: the old content moves a
 * short way toward the side it leaves by and fades while the new content comes in the same
 * short way from the other side. [page] is given the section to show, counted from 0. A page
 * that moves to a section by itself (after a choice in another) passes its own [pivot].
 */
@Composable
fun GemPivot(
    tabs: List<String>,
    modifier: Modifier = Modifier,
    stripMoves: Moves = StripMoves,
    caption: String? = null,
    pivot: PivotState = rememberPivotState { tabs.size },
    page: @Composable (Int) -> Unit,
) {
    val pager = pivot.pager
    val slideUnits = GemMotion.SectionSlide
    LaunchedEffect(pivot, tabs.size) { pivot.recentre() }
    // A focused field holds its page in place while it has focus, and with the sections
    // repeating, that page and its own repeat must never be laid out together; a field also
    // has no business keeping the keyboard up for a section being left. So moving between
    // sections takes focus away first.
    val focus = LocalFocusManager.current
    LaunchedEffect(pager) { snapshotFlow { pager.isScrollInProgress }.collect { if (it) focus.clearFocus() } }
    Column(modifier.fillMaxSize()) {
        // One motion layer for the strip and its caption, so they move as one piece. Both stand
        // a little in front of the page, so they show slightly larger and further out than the
        // content plane would put them; the numbers here are where they show. The caption is
        // placed by its baseline below the strip's foot, so it adds nothing to the strip's height.
        Box(Modifier.height(gemUnits(45f)).padding(start = gemUnits(StripLeft)).gemMotion(stripMoves)) {
            PivotStrip(tabs, pivot, Modifier.fillMaxHeight())
            if (caption != null) {
                GemText(caption, GemType.Heading, Modifier.padding(start = gemUnits(1f)).baselineAt(CaptionBaseline))
            }
        }
        // Each section keeps one key on every lap, so what it holds (where its list was
        // scrolled) is the same whichever way round it is reached.
        HorizontalPager(pager, Modifier.weight(1f).padding(top = gemUnits(6f)), key = { pivot.sectionOf(it) }) { index ->
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    // Where this page sits, in pages from the one in view.
                    val away = index - pager.currentPage - pager.currentPageOffsetFraction
                    translationX = -away * size.width + away.coerceIn(-1f, 1f) * size.width * slideUnits / 272f
                    alpha = 1f - abs(away).coerceIn(0f, 1f)
                },
            ) { page(pivot.sectionOf(index)) }
        }
    }
}

// Where the strip's names start and rest, and the caption's baseline, in units within the strip.
private const val StripLeft = 8f
private const val StripBaseline = 32f
private const val CaptionBaseline = 44f

/** How fast a drag of the names must be let go, in units a second, to carry on to the next section. */
private const val StripFling = 264f

/** How far each name in the strip reaches to the next one, by page, from its last layout. */
private class StripSteps {
    var first = 0
    var widths = IntArray(0)

    fun of(page: Int): Int = widths.getOrElse(page - first) { 0 }
}

/**
 * Dragging the names moves the pages under them, so much further that the names keep up with
 * the finger: a page's width for each name's width passed.
 */
private class StripDrag(private val pager: PagerState, private val steps: StripSteps) : DraggableState {
    private fun pagerPixels(finger: Float): Float {
        val position = pager.currentPage + pager.currentPageOffsetFraction
        // The name being crossed: the one in view going on, the one before it going back.
        val step = steps.of(if (finger < 0f) floor(position).toInt() else ceil(position).toInt() - 1)
        val stride = pager.layoutInfo.pageSize + pager.layoutInfo.pageSpacing
        return -finger * if (step > 0 && stride > 0) stride.toFloat() / step else 1f
    }

    override fun dispatchRawDelta(delta: Float) {
        pager.dispatchRawDelta(pagerPixels(delta))
    }

    override suspend fun drag(dragPriority: MutatePriority, block: suspend DragScope.() -> Unit) {
        pager.scroll(dragPriority) {
            val scroll = this
            object : DragScope {
                override fun dragBy(pixels: Float) {
                    scroll.scrollBy(pagerPixels(pixels))
                }
            }.block()
        }
    }
}

@Composable
private fun PivotStrip(tabs: List<String>, pivot: PivotState, modifier: Modifier) {
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    val pager = pivot.pager
    val sections = tabs.size
    val current = pager.currentPage
    // One lap of names from the one in view, and two back so the one before can slide in.
    val shown = PivotLoop.stripPages(current, sections)
    val steps = remember { StripSteps() }
    val drag = remember(pager) { StripDrag(pager, steps) }
    val fling = with(LocalDensity.current) { gemUnits(StripFling).toPx() }
    val moves = if (sections > 1) {
        listOf(
            CustomAccessibilityAction("next section") { scope.launch { pivot.toPage(pager.currentPage + 1) }; true },
            CustomAccessibilityAction("previous section") { scope.launch { pivot.toPage(pager.currentPage - 1) }; true },
        )
    } else {
        emptyList()
    }
    Layout(
        modifier = modifier.fillMaxWidth().draggable(
            drag,
            Orientation.Horizontal,
            enabled = sections > 1,
            onDragStopped = { velocity ->
                pivot.toPage(PivotLoop.settle(pager.currentPage + pager.currentPageOffsetFraction, velocity, fling))
            },
        ),
        content = {
            for (shownPage in shown) key(shownPage) {
                val section = pivot.sectionOf(shownPage)
                // Each section is offered once, from the one in view on; the others are its
                // repeats sliding in or out at the ends.
                val offered = PivotLoop.isOffered(shownPage - current, sections)
                // Each name takes a touch the strip's full height, though its letters sit by
                // their baseline inside it.
                Box(
                    Modifier.fillMaxHeight().then(
                        if (offered) {
                            Modifier
                                .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Tab) {
                                    scope.launch { pivot.animateTo(section) }
                                }
                                .semantics {
                                    selected = shownPage == current
                                    if (moves.isNotEmpty()) customActions = moves
                                }
                        } else {
                            Modifier.clearAndSetSemantics { }
                        },
                    ),
                ) {
                    BasicText(
                        text = tabs.getOrElse(section) { "" },
                        modifier = Modifier.baselineAt(StripBaseline),
                        style = GemType.Pivot.onCanvas(),
                        maxLines = 1,
                        softWrap = false,
                        color = ColorProducer {
                            val distance = shownPage - pager.currentPage - pager.currentPageOffsetFraction
                            palette.text.copy(alpha = lerp(1f, 0.4f, abs(distance).coerceIn(0f, 1f)) * PivotLoop.edge(distance, sections))
                        },
                    )
                }
            }
        },
    ) { measurables, constraints ->
        // Names sit 6 units apart (a little more as they show); the strip is the screen less its inset.
        val gap = (constraints.maxWidth * 6.25f / (272f - StripLeft)).toInt()
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity, minHeight = constraints.maxHeight)) }
        val starts = FloatArray(placeables.size)
        var x = 0
        placeables.forEachIndexed { index, placeable ->
            starts[index] = x.toFloat()
            x += placeable.width + gap
        }
        steps.first = shown.first
        steps.widths = IntArray(placeables.size) { placeables[it].width + gap }
        layout(constraints.maxWidth, constraints.maxHeight) {
            // The strip slides with the pages, one name's width for each page, so the name in
            // view rests at the left edge and the slide goes on unbroken across the lap's seam.
            // Read here, the pages' place moves the names without measuring them again.
            val fraction = pager.currentPageOffsetFraction
            val at = (pager.currentPage - shown.first).coerceIn(0, placeables.lastIndex)
            val toward = (at + if (fraction >= 0f) 1 else -1).coerceIn(0, placeables.lastIndex)
            val slid = lerp(starts[at], starts[toward], abs(fraction))
            placeables.forEachIndexed { index, placeable -> placeable.place((starts[index] - slid).roundToInt(), 0) }
        }
    }
}
