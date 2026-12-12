package io.github.xerootg.gemstone.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.toSize
import io.github.xerootg.gemstone.motion.GemMotion
import io.github.xerootg.gemstone.motion.Settle
import kotlinx.coroutines.delay
import kotlin.math.abs

/*
 * The one frame every scrolling list on the launcher stands in. A screen says what its list holds
 * and what state it is in; the frame owns where the list starts, the gap it opens with, the room
 * it ends with, the scroll bar, the line or stand-ins while it loads, the fade as its rows arrive,
 * the line in place of rows that are not there, and, on a form, the keyboard.
 */

/** The gap every list opens with, in units: about a quarter of a row. */
const val ListLead = 16f

/** Blank units after a list's last row, so it can scroll up clear of the bottom edge. */
const val RunOut = 64f

/**
 * How far the foot of a list keeps clear of the bottom of the screen: the navigation bar's
 * height, or that of a taller bar the system reports only as tappable, whichever is more. A list
 * already lifted [aboveKeyboard] (every form) keeps only what of that the keyboard does not cover;
 * see [footRoom].
 */
@Composable
fun listFoot(aboveKeyboard: Boolean = false): Dp {
    val density = LocalDensity.current
    val bars = maxOf(WindowInsets.navigationBars.getBottom(density), WindowInsets.tappableElement.getBottom(density))
    val keyboard = if (aboveKeyboard) WindowInsets.ime.getBottom(density) else 0
    return with(density) { footRoom(bars, keyboard).toDp() }
}

/**
 * The room, in pixels, a list's foot keeps for [bars] at the bottom of the screen while a keyboard
 * [keyboard] tall is up under it. The keyboard's own room already covers the bar, so while it is
 * up the bar's room is left out rather than added under it; with no keyboard it is the bar's.
 */
internal fun footRoom(bars: Int, keyboard: Int): Int = (bars - keyboard).coerceAtLeast(0)

/** How long the rows that arrive after a list has been loading take to fade in, in frames. */
const val ArrivalFrames = 14

/** The stand-in covers a loading list of albums shows: how many, how large and how far apart, in units. */
const val StandInCovers = 3
const val StandInCover = 128f
const val StandInPitch = 132f

/** How bright the faint square that holds a cover's place is, against the text colour. */
const val FaintSquare = 0.2f

/** What a list shows while it is still loading, after whatever it already holds. */
enum class LoadingLook {
    /** The counting loading line. */
    Line,

    /** Three faint covers where the first album rows will be. */
    Covers,
}

/**
 * Where the content of the block being laid out starts, in units from the top of the screen: a
 * page's content top, or under a twist's strip, where its sections start. A list measures its own
 * start against [listLine] from this.
 */
val LocalContentStart = compositionLocalOf { 0f }

/** Where the page's lists start, in units from the top of the screen; see [GemScreen]. */
val LocalListLine = compositionLocalOf { ListTop }

/** Where lists start on the page being laid out, in units from the top of the screen. */
val listLine: Float
    @Composable get() = LocalListLine.current

/**
 * A scrolling list in the launcher's frame. It starts at [top] units from the top of the screen,
 * measured against where its block starts ([LocalContentStart]), so a list in a block that starts
 * higher (a page with no twist above it, whose content starts at the strip's height) still lays out
 * from the list line; in a block that starts lower it stays at the block's top. It is meant to be
 * the first thing in its block: anything placed above it inside the block is not counted.
 * It opens with the [ListLead] gap, ends with room for the bottom bar and [RunOut] more, and shows
 * the scroll bar while it moves. An [index] list leaves room at the right for the alphabet down
 * that edge and draws no bar, as the index already tells where it is.
 *
 * While [loading] it shows, after whatever [content] already holds (a toolbar, a heading), the
 * [placeholder]: the counting loading line or faint covers where the first album rows will be,
 * [standInLead] units below it, the room of a heading that comes only with the rows.
 * When loading ends, everything that was not there meanwhile fades in as one block over
 * [ArrivalFrames] frames, whatever the page's own move is doing, if a stand-in was ever seen; rows
 * that come before the loading line has held back for its moment show at once, as does every row
 * of a list that never waited. [empty], given when there is nothing to list, is the status line after the content.
 *
 * A [form] keeps its foot above the keyboard and takes the keyboard away when attention leaves the
 * text: as a finger starts to scroll it, and at a tap anywhere in it but on a text box; see [Form].
 */
@Composable
fun GemList(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    top: Float = listLine,
    loading: Boolean = false,
    placeholder: LoadingLook = LoadingLook.Line,
    standInLead: Float = 0f,
    empty: CharSequence? = null,
    form: Boolean = false,
    index: Boolean = false,
    content: LazyListScope.() -> Unit = {},
) {
    val arrival = rememberArrivalFade(loading, seenAtOnce = placeholder == LoadingLook.Covers)
    val start = LocalContentStart.current
    // While it waits the list lays out on a place of its own, so a place the caller brought back
    // (after a rotation) is not cut back to the stand-ins before the rows it points into arrive.
    val waiting = rememberLazyListState()
    val shown = if (loading) waiting else state
    Form(form) { taps ->
        LazyColumn(
            modifier
                .fillMaxSize()
                .padding(top = gemUnits(listOffset(top, start)))
                .then(if (form) Modifier.imePadding().then(taps) else Modifier)
                .then(if (index) Modifier.padding(end = scrubberWidth()) else Modifier.scrollBar(shown)),
            shown,
            contentPadding = PaddingValues(top = gemUnits(ListLead), bottom = listFoot(aboveKeyboard = form) + gemUnits(RunOut)),
        ) {
            val counted = ArrivingList(this, arrival)
            counted.content()
            if (empty != null && !loading) counted.item(key = EmptyKey) { Status(empty) }
            if (loading) {
                arrival.held = counted.count
                if (standInLead > 0f) item(key = "$LoadingKey-lead") { Box(Modifier.height(gemUnits(standInLead))) }
                when (placeholder) {
                    LoadingLook.Line -> item(key = LoadingKey) { Status("loading", busy = true) }
                    LoadingLook.Covers -> items(StandInCovers, key = { "$LoadingKey$it" }) { StandInCoverBox(spoken = it == 0) }
                }
            }
        }
    }
}

/**
 * The grid twin of [GemList]: the same start, room at the foot, loading line, late fade and empty
 * line, in [columns]. A grid shows nothing of its own while it waits, so when its tiles arrive the
 * whole grid fades in as one block. A grid whose tiles carry no inset of their own at the top
 * passes its own [lead]. Like the list, an [index] grid leaves room for the alphabet and any other
 * shows the scroll bar.
 */
@Composable
fun GemGrid(
    columns: GridCells,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    top: Float = listLine,
    lead: Float = ListLead,
    loading: Boolean = false,
    empty: CharSequence? = null,
    index: Boolean = false,
    content: LazyGridScope.() -> Unit = {},
) {
    val arrival = rememberArrivalFade(loading, seenAtOnce = false)
    val start = LocalContentStart.current
    // A place of its own while it waits, as the list's.
    val waiting = rememberLazyGridState()
    val shown = if (loading) waiting else state
    // Nothing of the grid's own is held while it waits, so all of it is what arrives.
    if (loading) arrival.held = 0
    LazyVerticalGrid(
        columns,
        modifier
            .fillMaxSize()
            .padding(top = gemUnits(listOffset(top, start)))
            .then(if (index) Modifier.padding(end = scrubberWidth()) else Modifier.scrollBar(shown))
            .graphicsLayer { alpha = if (loading) 1f else arrival.alphaOf(0) },
        shown,
        contentPadding = PaddingValues(top = gemUnits(lead), bottom = listFoot() + gemUnits(RunOut)),
    ) {
        content()
        val whole: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
        if (empty != null && !loading) item(key = EmptyKey, span = whole) { Status(empty) }
        if (loading) item(key = LoadingKey, span = whole) { Status("loading", busy = true) }
    }
}

private const val EmptyKey = "gem-list-empty"
private const val LoadingKey = "gem-list-loading"

/**
 * A faint square where an album row's cover will be, as tall as the row. The first is [spoken] as
 * loading, so a screen reader hears what the loading line would have said, once for the group.
 */
@Composable
private fun StandInCoverBox(spoken: Boolean) {
    val said = if (spoken) Modifier.semantics { contentDescription = "loading" } else Modifier
    Box(Modifier.height(gemUnits(StandInPitch)).then(said)) {
        Box(Modifier.size(gemUnits(StandInCover)).background(LocalPalette.current.text.copy(alpha = FaintSquare)))
    }
}

/**
 * How far the rows that came after a wait have faded in: [held] is how many items the list held
 * while it waited (none of them fade), and the rest take [alpha]. A list that has not waited holds
 * every item, so nothing fades.
 */
internal class ArrivalFade(private val fade: Animatable<Float, *>) {
    var held = Int.MAX_VALUE

    /** Whether a stand-in has been on screen during this wait, so what replaces it fades in. */
    var seen = false

    fun alphaOf(index: Int): Float = if (index < held) 1f else fade.value
}

/**
 * The fade for a list that may be [loading]: when loading ends, the rows that were not there
 * meanwhile fade in over [ArrivalFrames] frames with a fast start, whatever the page is doing. It
 * fades only if a stand-in was seen: one that shows from the start ([seenAtOnce], the covers), or
 * the loading line once its [DotsHoldBack] has passed. Rows that come sooner replace nothing anyone
 * saw, so they show at once.
 */
@Composable
internal fun rememberArrivalFade(loading: Boolean, seenAtOnce: Boolean): ArrivalFade {
    val fade = remember { Animatable(1f) }
    val arrival = remember { ArrivalFade(fade) }
    LaunchedEffect(loading) {
        if (loading) {
            // Set as it starts waiting, so what is still to come is drawn unseen until it arrives.
            fade.snapTo(0f)
            arrival.seen = seenAtOnce
            if (!seenAtOnce) {
                delay(GemMotion.frames(DotsHoldBack).toLong())
                arrival.seen = true
            }
        } else if (arrival.held != Int.MAX_VALUE) {
            if (arrival.seen) fade.animateTo(1f, tween(GemMotion.frames(ArrivalFrames), easing = Settle.Standard)) else fade.snapTo(1f)
            arrival.held = Int.MAX_VALUE
            arrival.seen = false
        }
    }
    return arrival
}

/**
 * An item's content under its arrival fade, by its place in the list. Stacked, as the list itself
 * stacks what one item puts out (a gap and then a button), rather than laid over each other.
 */
@Composable
private fun Arriving(arrival: ArrivalFade, index: Int, content: @Composable () -> Unit) {
    Column(Modifier.graphicsLayer { alpha = arrival.alphaOf(index) }) { content() }
}

/** A list's own scope with each item placed under the arrival fade and counted as it is added. */
private class ArrivingList(private val base: LazyListScope, private val arrival: ArrivalFade) : LazyListScope {
    var count = 0
        private set

    // The fade is read through a local: inside an item the scope's own members are out of reach.
    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        val at = count++
        val fade = arrival
        base.item(key, contentType) { Arriving(fade, at) { content() } }
    }

    override fun items(
        count: Int,
        key: ((index: Int) -> Any)?,
        contentType: (index: Int) -> Any?,
        itemContent: @Composable LazyItemScope.(index: Int) -> Unit,
    ) {
        val from = this.count
        this.count += count
        val fade = arrival
        base.items(count, key, contentType) { index -> Arriving(fade, from + index) { itemContent(index) } }
    }

    override fun stickyHeader(key: Any?, contentType: Any?, content: @Composable LazyItemScope.(Int) -> Unit) {
        val at = count++
        val fade = arrival
        base.stickyHeader(key, contentType) { index -> Arriving(fade, at) { content(index) } }
    }
}

/**
 * The text boxes of the form being laid out, so a tap in the form can tell a tap on one of them
 * from a tap anywhere else.
 */
class FormFields {
    private val boxes = HashMap<Any, LayoutCoordinates>()

    internal fun place(key: Any, at: LayoutCoordinates) {
        boxes[key] = at
    }

    internal fun remove(key: Any) {
        boxes.remove(key)
    }

    /** Whether [at], a point in [within], lies on one of the boxes. */
    internal fun hit(within: LayoutCoordinates, at: Offset): Boolean = boxes.values.any { box ->
        box.isAttached && within.isAttached && Rect(Offset.Zero, box.size.toSize()).contains(box.localPositionOf(within, at))
    }
}

/** The form's text boxes, for a [GemTextBox] in one to make itself known; none outside a form. */
val LocalFormFields = staticCompositionLocalOf<FormFields?> { null }

/** Marks a text box as one of its form's, so a tap on it keeps the keyboard. */
fun Modifier.formField(): Modifier = composed {
    val fields = LocalFormFields.current ?: return@composed Modifier
    val key = remember { Any() }
    DisposableEffect(fields) { onDispose { fields.remove(key) } }
    onGloballyPositioned { fields.place(key, it) }
}

/**
 * The keyboard handling of a form, for a list or any other scrolling block that holds text boxes:
 * its text boxes are made known to it, and [content] is handed the modifier to put on the block,
 * which takes the keyboard away at a tap anywhere in it but on a text box (a row, a button or the
 * empty space between them) and as soon as a finger starts to move it up or down, unless that
 * finger came down on a text box, where it may be selecting text or moving the cursor. Only a finger
 * counts: when the block scrolls by itself, as it does to keep a focused box clear of the keyboard
 * that has just come up, the keyboard stays. It only watches, so whatever was touched still does
 * what it does. When not [enabled], [content] gets a plain modifier and the keyboard is left alone.
 */
@Composable
fun Form(enabled: Boolean = true, content: @Composable (Modifier) -> Unit) {
    if (!enabled) return content(Modifier)
    val fields = remember { FormFields() }
    CompositionLocalProvider(LocalFormFields provides fields) { content(Modifier.formTouches(fields)) }
}

private fun Modifier.formTouches(fields: FormFields): Modifier = composed {
    val focus = LocalFocusManager.current
    val holder = remember { CoordinatesHolder() }
    onGloballyPositioned { holder.at = it }.pointerInput(fields) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // Moving from a text box draws a selection or the cursor, and must not end the editing.
            val onField = holder.at?.let { fields.hit(it, down.position) } == true
            val slop = viewConfiguration.touchSlop
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                val moved = change.position - down.position
                // Past the slop up or down, the finger is scrolling; sideways it is turning the page.
                if (abs(moved.y) > slop) {
                    if (!onField) focus.clearFocus()
                    break
                }
                if (moved.getDistance() > slop) break
                if (!change.pressed) {
                    val block = holder.at
                    if (block == null || !fields.hit(block, change.position)) focus.clearFocus()
                    break
                }
            }
        }
    }
}

private class CoordinatesHolder(var at: LayoutCoordinates? = null)

/**
 * How far down a list is placed in its block, in units: from [start], where the block starts, to
 * [top], where the list should, or none when the block starts lower than that.
 */
internal fun listOffset(top: Float, start: Float): Float = (top - start).coerceAtLeast(0f)
