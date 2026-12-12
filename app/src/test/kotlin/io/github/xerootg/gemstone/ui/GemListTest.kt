package io.github.xerootg.gemstone.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import io.github.xerootg.gemstone.motion.GemMotion
import io.github.xerootg.gemstone.motion.Settle
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import io.github.xerootg.gemstone.TestRecomposer
import io.github.xerootg.gemstone.music.AlbumHeadingRoom
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** The list frame: where a list starts, its gap and stand-ins, the fade as rows arrive, and the keyboard on a form. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GemListTest {
    @get:Rule
    val screen = TestRecomposer()

    @Test
    fun aListLaysOutFromTheListLineWhereverItsBlockStarts() {
        // Under a twist's strip the block already starts on the line; with no strip it starts higher.
        assertEquals(0f, listOffset(ListTop, ListTop), 0f)
        assertEquals(ListTop - StripTop, listOffset(ListTop, StripTop), 0f)
        // A list placed lower than its line stays where it is.
        assertEquals(0f, listOffset(ListTop, 140f), 0f)
        // A page whose content starts at the strip's height holds a twist; any other starts its lists where its content does.
        assertEquals(ListTop, listLineFor(StripTop), 0f)
        assertEquals(ListTop, listLineFor(ListTop), 0f)
        assertEquals(75f, listLineFor(75f), 0f)
        // Under the strip and the gap below it, a twist's sections start on the list line.
        assertEquals(ListTop, StripTop + 45f + 6f, 0f)
    }

    @Test
    fun theFirstRowComesTheListsGapBelowTheListLine() {
        var top = -1f
        var unit = 0f
        compose {
            unit = with(LocalDensity.current) { gemUnits(1f).toPx() }
            // A page with no twist whose content starts at the strip's height.
            CompositionLocalProvider(LocalContentStart provides StripTop, LocalListLine provides listLineFor(StripTop)) {
                GemList { item { Box(Modifier.fillMaxWidth().height(gemUnits(48f)).onGloballyPositioned { top = it.positionInRoot().y }) } }
            }
        }
        // The block starts at the window's top here, standing for the page's content top.
        assertEquals((ListTop - StripTop + ListLead) * unit, top, 1f)
    }

    @Test
    fun aListUnderATwistStartsOnTheLineAndOpensWithTheGap() {
        var top = -1f
        var unit = 0f
        compose {
            unit = with(LocalDensity.current) { gemUnits(1f).toPx() }
            CompositionLocalProvider(LocalContentStart provides ListTop, LocalListLine provides ListTop) {
                GemList { item { Box(Modifier.fillMaxWidth().height(gemUnits(48f)).onGloballyPositioned { top = it.positionInRoot().y }) } }
            }
        }
        assertEquals(ListLead * unit, top, 1f)
    }

    @Test
    fun whatOneItemPutsOutIsStackedNotLaidOver() {
        val tops = mutableMapOf<String, Float>()
        var unit = 0f
        compose {
            unit = with(LocalDensity.current) { gemUnits(1f).toPx() }
            GemList {
                item {
                    Box(Modifier.fillMaxWidth().height(gemUnits(24f)).onGloballyPositioned { tops["gap"] = it.positionInRoot().y })
                    Box(Modifier.fillMaxWidth().height(gemUnits(48f)).onGloballyPositioned { tops["button"] = it.positionInRoot().y })
                }
            }
        }
        assertEquals(24f * unit, tops.getValue("button") - tops.getValue("gap"), 1f)
    }

    @Test
    fun anEmptyListSaysSoWhereItsFirstRowWouldBe() {
        val state = LazyListState()
        var unit = 0f
        compose {
            unit = with(LocalDensity.current) { gemUnits(1f).toPx() }
            CompositionLocalProvider(LocalContentStart provides ListTop) { GemList(state = state, empty = "nothing here") }
        }
        assertTrue(texts().toString(), "nothing here" in texts())
        // The line's own hang of 16 then puts its words 32 below the content top.
        val first = state.layoutInfo.visibleItemsInfo.single()
        assertEquals(0, first.offset)
        assertEquals(ListLead * unit, state.layoutInfo.beforeContentPadding.toFloat(), 1f)
    }

    @Test
    fun theListEndsWithRoomToScrollClearOfTheBottomBar() {
        val state = LazyListState()
        var unit = 0f
        compose {
            unit = with(LocalDensity.current) { gemUnits(1f).toPx() }
            GemList(state = state) { item { Box(Modifier.height(gemUnits(48f))) } }
        }
        // No bars in the test's window: the run-out alone.
        assertEquals(RunOut * unit, state.layoutInfo.afterContentPadding.toFloat(), 1f)
    }

    @Test
    fun whileTypingAFormLeavesOutTheNavigationBarsRoom() {
        // With no keyboard the foot keeps the bar's room; the keyboard's own room covers the bar.
        assertEquals(48, footRoom(bars = 48, keyboard = 0))
        assertEquals(0, footRoom(bars = 48, keyboard = 800))
        assertEquals(8, footRoom(bars = 48, keyboard = 40))
    }

    @Test
    fun aListTakesTheModifierAndThePlaceItIsGiven() {
        // A page that pulls down to refresh, and watches how far it has scrolled, hands both to the frame.
        var pulled = 0
        val state = LazyListState()
        compose {
            GemList(Modifier.nestedScroll(rememberPullDown { pulled++ }), state) {
                items((1..60).toList()) { Box(Modifier.fillMaxWidth().height(gemUnits(48f))) }
            }
        }
        drag(100f, 500f, 300f)
        assertEquals(1, pulled)
        drag(100f, 800f, -500f)
        assertTrue(state.firstVisibleItemIndex > 0)
    }

    @Test
    fun anItemPageHandsItsPullAndPlaceToItsList() {
        var pulled = 0
        val state = LazyListState()
        compose {
            GemItemPage("page", "title", null, listModifier = Modifier.nestedScroll(rememberPullDown { pulled++ }), listState = state) {
                items((1..60).toList()) { Box(Modifier.fillMaxWidth().height(gemUnits(48f))) }
            }
        }
        drag(100f, 500f, 300f)
        assertEquals(1, pulled)
        drag(100f, 800f, -500f)
        assertTrue(state.firstVisibleItemIndex > 0)
    }

    @Test
    fun whileLoadingFaintCoversStandWhereTheFirstAlbumRowsWillBe() {
        var unit = 0f
        compose {
            unit = with(LocalDensity.current) { gemUnits(1f).toPx() }
            CompositionLocalProvider(LocalContentStart provides ListTop) {
                GemList(loading = true, placeholder = LoadingLook.Covers) { item { Box(Modifier.height(gemUnits(56f))) } }
            }
        }
        // After the list's gap and what it already holds (a toolbar), the first cover in the first
        // album row's place, as tall as the row, so the rest follow at the rows' pitch.
        val cover = firstCover()
        assertEquals((ListLead + 56f) * unit, cover.top, 2f)
        assertEquals(StandInPitch * unit, cover.height, 2f)
    }

    @Test
    fun coversUnderAHeadingThatComesWithTheRowsStandWhereTheFirstRowWillBe() {
        // An artist's albums: a toolbar, then once they arrive the albums heading and the rows.
        val loading = mutableStateOf(true)
        var row = -1f
        compose {
            CompositionLocalProvider(LocalContentStart provides ListTop) {
                GemList(loading = loading.value, placeholder = LoadingLook.Covers, standInLead = AlbumHeadingRoom) {
                    item { Box(Modifier.height(gemUnits(56f))) }
                    if (!loading.value) {
                        item { Heading("2 albums", room = AlbumHeadingRoom) }
                        items(listOf(1, 2)) { at ->
                            Box(Modifier.fillMaxWidth().height(gemUnits(StandInPitch)).onGloballyPositioned { if (at == 1) row = it.positionInRoot().y })
                        }
                    }
                }
            }
        }
        val cover = firstCover().top
        loading.value = false
        frame()
        assertEquals(cover, row, 2f)
    }

    @Test
    fun aPlaceBroughtBackOutlastsTheWait() {
        // After a rotation the list's place comes back before its rows do.
        val state = LazyListState(firstVisibleItemIndex = 30)
        val loading = mutableStateOf(true)
        compose {
            GemList(state = state, loading = loading.value) {
                if (!loading.value) items((1..60).toList()) { Box(Modifier.fillMaxWidth().height(gemUnits(48f))) }
            }
        }
        pass(500)
        loading.value = false
        frame()
        assertEquals(30, state.firstVisibleItemIndex)
    }

    @Test
    fun theCoversAreHeardAsLoadingOnce() {
        compose { GemList(loading = true, placeholder = LoadingLook.Covers) }
        val said = nodes().flatMap { it.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() } }
        assertEquals(listOf("loading"), said)
    }

    @Test
    fun whileLoadingTheLoadingLineCountsAfterItsHoldBack() {
        compose { GemList(loading = true) }
        assertFalse(texts().any { it.startsWith("loading") })
        pass(GemMotion.frames(DotsHoldBack + 2).toLong())
        assertTrue(texts().toString(), texts().any { it.startsWith("loading") })
    }

    @Test
    fun whatArrivesAfterAWaitFadesInAsOneBlockWithAFastStart() {
        val loading = mutableStateOf(true)
        var arrival: ArrivalFade? = null
        compose { arrival = rememberArrivalFade(loading.value, seenAtOnce = false) }
        val fade = arrival!!
        // What was there while it waited (a toolbar) is never faded.
        fade.held = 1
        // Long enough for the loading line to have shown.
        pass(GemMotion.frames(DotsHoldBack + 2).toLong())
        loading.value = false
        frame()
        assertEquals(1f, fade.alphaOf(0), 0f)
        assertTrue("${fade.alphaOf(1)}", fade.alphaOf(1) < 0.5f)
        assertEquals(fade.alphaOf(1), fade.alphaOf(7), 0f)
        // Halfway through, a fast start has it well past half.
        pass(GemMotion.frames(ArrivalFrames / 2).toLong())
        val half = fade.alphaOf(1)
        assertTrue("$half", half > 0.6f && half < 1f)
        pass(GemMotion.frames(ArrivalFrames).toLong())
        assertEquals(1f, fade.alphaOf(1), 0f)
        assertEquals(Int.MAX_VALUE, fade.held)
    }

    @Test
    fun aListThatNeverWaitedShowsItsRowsAtOnce() {
        var arrival: ArrivalFade? = null
        compose { arrival = rememberArrivalFade(false, seenAtOnce = false) }
        assertEquals(1f, arrival!!.alphaOf(0), 0f)
        assertEquals(1f, arrival!!.alphaOf(100), 0f)
    }

    @Test
    fun rowsThatComeBeforeTheLoadingLineShowsAppearAtOnce() {
        val loading = mutableStateOf(true)
        var arrival: ArrivalFade? = null
        compose { arrival = rememberArrivalFade(loading.value, seenAtOnce = false) }
        val fade = arrival!!
        fade.held = 0
        pass(32)
        loading.value = false
        pass(16)
        assertEquals(1f, fade.alphaOf(0), 0f)
        assertEquals(Int.MAX_VALUE, fade.held)
    }

    @Test
    fun rowsThatReplaceStandInCoversFadeEvenAfterAShortWait() {
        val loading = mutableStateOf(true)
        var arrival: ArrivalFade? = null
        compose { arrival = rememberArrivalFade(loading.value, seenAtOnce = true) }
        val fade = arrival!!
        fade.held = 0
        pass(32)
        loading.value = false
        frame()
        assertTrue("${fade.alphaOf(0)}", fade.alphaOf(0) < 0.5f)
    }

    @Test
    fun theArrivalCurveStartsFast() {
        // The fade's curve, a frame in, has covered more than its even share.
        val first = Settle.Standard.transform(1f / ArrivalFrames)
        assertTrue("$first", first > 1f / ArrivalFrames * 2)
        assertEquals(1f, Settle.Standard.transform(1f), 0.001f)
    }

    @Test
    fun onAFormATapOffTheTextBoxTakesTheKeyboardAway() {
        val focused = mutableStateOf(false)
        val ask = FocusRequester()
        val rows = mutableMapOf<String, Float>()
        compose {
            GemList(form = true) {
                item {
                    GemTextBox("", {}, "name", Modifier.focusRequester(ask).onFocusChanged { focused.value = it.isFocused }.onGloballyPositioned { rows["box"] = it.positionInRoot().y + it.size.height / 2f }, kind = EntryKind.Line)
                }
                item { Box(Modifier.fillMaxWidth().height(gemUnits(48f)).onGloballyPositioned { rows["row"] = it.positionInRoot().y + it.size.height / 2f }) }
            }
        }
        ask.requestFocus()
        frame()
        assertTrue(focused.value)
        // A tap on the box itself keeps it.
        tap(100f, rows.getValue("box"))
        assertTrue(focused.value)
        // A tap on a row that is not a text box takes it away.
        tap(100f, rows.getValue("row"))
        assertFalse(focused.value)
        ask.requestFocus()
        frame()
        assertTrue(focused.value)
        // So does a tap on the empty space under the rows.
        tap(100f, rows.getValue("row") + 200f)
        assertFalse(focused.value)
    }

    @Test
    fun onAFormScrollingTakesTheKeyboardAway() {
        val focused = mutableStateOf(false)
        val ask = FocusRequester()
        compose {
            GemList(form = true) {
                item { GemTextBox("", {}, "name", Modifier.focusRequester(ask).onFocusChanged { focused.value = it.isFocused }, kind = EntryKind.Line) }
                items((1..60).toList()) { Box(Modifier.fillMaxWidth().height(gemUnits(48f))) }
            }
        }
        ask.requestFocus()
        frame()
        assertTrue(focused.value)
        drag(100f, 700f, -400f)
        assertFalse(focused.value)
    }

    @Test
    fun onAFormAFingerDrawnFromTheTextBoxKeepsTheKeyboard() {
        // As when it is held to select text and then drawn on to extend the selection.
        val focused = mutableStateOf(false)
        val ask = FocusRequester()
        var box = 0f
        compose {
            GemList(form = true) {
                item {
                    GemTextBox("one\ntwo\nthree", {}, "body", Modifier.focusRequester(ask).onFocusChanged { focused.value = it.isFocused }.onGloballyPositioned { box = it.positionInRoot().y + it.size.height / 2f }, kind = EntryKind.Literal)
                }
                items((1..60).toList()) { Box(Modifier.fillMaxWidth().height(gemUnits(48f))) }
            }
        }
        ask.requestFocus()
        frame()
        assertTrue(focused.value)
        drag(100f, box, 200f, holdFirst = 600)
        assertTrue(focused.value)
        drag(100f, box, -200f)
        assertTrue(focused.value)
    }

    @Test
    fun onAFormTheListScrollingByItselfKeepsTheKeyboard() {
        // As when it brings a focused box clear of a keyboard that has just come up.
        val focused = mutableStateOf(false)
        val ask = FocusRequester()
        val state = LazyListState()
        var scope: CoroutineScope? = null
        compose {
            scope = rememberCoroutineScope()
            GemList(state = state, form = true) {
                items((1..3).toList()) { Box(Modifier.fillMaxWidth().height(gemUnits(48f))) }
                item { GemTextBox("", {}, "name", Modifier.focusRequester(ask).onFocusChanged { focused.value = it.isFocused }, kind = EntryKind.Line) }
                items((1..30).toList()) { Box(Modifier.fillMaxWidth().height(gemUnits(48f))) }
            }
        }
        ask.requestFocus()
        frame()
        assertTrue(focused.value)
        // Over several frames, as such a scroll runs, with the list marked as scrolling all the while.
        scope!!.launch { state.animateScrollBy(100f) }
        pass(48)
        assertTrue(state.isScrollInProgress)
        pass(400)
        assertTrue(state.firstVisibleItemScrollOffset > 0)
        assertTrue(focused.value)
        // A sideways finger, turning the page rather than scrolling, keeps it too.
        dragSideways(100f, 400f, 300f)
        assertTrue(focused.value)
    }

    @Test
    fun aListThatIsNotAFormLeavesTheKeyboardAlone() {
        val focused = mutableStateOf(false)
        val ask = FocusRequester()
        var row = 0f
        compose {
            GemList {
                item { GemTextBox("", {}, "name", Modifier.focusRequester(ask).onFocusChanged { focused.value = it.isFocused }, kind = EntryKind.Line) }
                item { Box(Modifier.fillMaxWidth().height(gemUnits(48f)).onGloballyPositioned { row = it.positionInRoot().y + it.size.height / 2f }) }
            }
        }
        ask.requestFocus()
        frame()
        tap(100f, row)
        assertTrue(focused.value)
    }

    @Test
    fun theDoneKeyDoesWhatTheFormsButtonDoes() {
        var done = 0
        val ask = FocusRequester()
        compose { GemTextBox("milk", {}, "new task", Modifier.focusRequester(ask), kind = EntryKind.Label, onDone = { done++ }) }
        ask.requestFocus()
        frame()
        val box = nodes().first { SemanticsProperties.EditableText in it.config }
        box.config[androidx.compose.ui.semantics.SemanticsActions.OnImeAction].action!!.invoke()
        assertEquals(1, done)
    }

    private var controller: ActivityController<ComponentActivity>? = null

    private fun compose(content: @Composable () -> Unit) {
        controller?.pause()?.stop()?.destroy()
        val built = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = built
        built.get().setContent(screen.recomposer, content)
        frame()
    }

    /** Where the first stand-in cover, the one heard as loading, stands in the window. */
    private fun firstCover() = nodes().first { it.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() } == listOf("loading") }.boundsInRoot

    private fun texts(): List<String> = nodes().flatMap { it.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { text -> text.text } }

    private fun nodes(): List<SemanticsNode> {
        fun find(view: View): ViewRootForTest? = view as? ViewRootForTest ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        val root = find(controller!!.get().window.decorView)!!.semanticsOwner.unmergedRootSemanticsNode
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return walk(root)
    }

    private fun frame() {
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idle()
        val view = controller!!.get().window.decorView
        view.draw(Canvas(Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun pass(millis: Long) {
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
        frame()
    }

    private fun touch(down: Long, at: Long, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(down, at, action, x, y, 0)
        controller!!.get().window.decorView.dispatchTouchEvent(event)
        event.recycle()
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** A press and a lift at one place, a moment apart. */
    private fun tap(x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        touch(down, down, MotionEvent.ACTION_DOWN, x, y)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        touch(down, down + 50, MotionEvent.ACTION_UP, x, y)
        frame()
    }

    /** A finger held [holdFirst] millis and then drawn [dy] pixels up or down from ([x], [y]) over a few frames. */
    private fun drag(x: Float, y: Float, dy: Float, holdFirst: Long = 0) {
        val down = SystemClock.uptimeMillis()
        touch(down, down, MotionEvent.ACTION_DOWN, x, y)
        if (holdFirst > 0) shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(holdFirst))
        val steps = 10
        for (step in 1..steps) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            touch(down, down + holdFirst + step * 16L, MotionEvent.ACTION_MOVE, x, y + dy * step / steps)
        }
        touch(down, down + holdFirst + (steps + 1) * 16L, MotionEvent.ACTION_UP, x, y + dy)
        frame()
    }

    /** A finger drawn [dx] pixels sideways from ([x], [y]) over a few frames. */
    private fun dragSideways(x: Float, y: Float, dx: Float) {
        val down = SystemClock.uptimeMillis()
        touch(down, down, MotionEvent.ACTION_DOWN, x, y)
        val steps = 10
        for (step in 1..steps) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            touch(down, down + step * 16L, MotionEvent.ACTION_MOVE, x + dx * step / steps, y)
        }
        touch(down, down + (steps + 1) * 16L, MotionEvent.ACTION_UP, x + dx, y)
        frame()
    }

    @After
    fun close() {
        controller?.pause()?.stop()?.destroy()
    }
}
