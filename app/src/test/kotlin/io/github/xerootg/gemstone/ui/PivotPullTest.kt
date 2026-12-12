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
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.toSize
import io.github.xerootg.gemstone.TestRecomposer
import io.github.xerootg.gemstone.motion.LocalScreenMotion
import io.github.xerootg.gemstone.motion.LocalTransition
import io.github.xerootg.gemstone.motion.Phase
import io.github.xerootg.gemstone.motion.ScreenMotion
import io.github.xerootg.gemstone.motion.SectionMoves
import io.github.xerootg.gemstone.motion.TransitionScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.Duration
import kotlin.math.abs

/**
 * A twist on a page, composed for real: a finger on the content pulls only the section in view,
 * and letting go either settles it back or hands over to the one timed change; and the strip
 * moves on its own rather than inside the sections' move.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
class PivotPullTest {
    @get:Rule
    val screen = TestRecomposer()

    private class Seen {
        lateinit var pivot: PivotState
        val composed = mutableSetOf<Int>()
        val content = mutableMapOf<Int, LayoutCoordinates>()
        val transition: MutableState<TransitionScope> = mutableStateOf(TransitionScope(Phase.Idle, { 1f }))
    }

    private fun settle(controller: ActivityController<ComponentActivity>, millis: Long = 500) {
        repeat(3) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
            val view = controller.get().window.decorView
            view.draw(Canvas(Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)))
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Draws a frame with no time passing, so nothing animating moves on. */
    private fun frame(controller: ActivityController<ComponentActivity>) {
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idle()
        val view = controller.get().window.decorView
        view.draw(Canvas(Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun compose(sectionMoves: (Int) -> SectionMoves = { SectionMoves.Standard }): Pair<ActivityController<ComponentActivity>, Seen> {
        val seen = Seen()
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val tabs = listOf("artists", "albums", "songs")
        controller.get().setContent(screen.recomposer) {
            CompositionLocalProvider(LocalTransition provides seen.transition.value, LocalScreenMotion provides ScreenMotion.SectionList) {
                GemScreen("music", contentTop = StripTop) {
                    seen.pivot = rememberPivotState { tabs.size }
                    GemPivot(tabs, pivot = seen.pivot, sectionMoves = sectionMoves) { section ->
                        seen.composed += section
                        Box(Modifier.fillMaxSize().onGloballyPositioned { seen.content[section] = it })
                    }
                }
            }
        }
        settle(controller)
        return controller to seen
    }

    private var lastTouch = 0L
    private var lastDown = 0L

    /** A finger put down on the content and moved [steps] times by [dx], [stepMillis] apart. */
    private fun drag(controller: ActivityController<ComponentActivity>, dx: Float, steps: Int, stepMillis: Long, lift: Boolean) {
        val view = controller.get().window.decorView
        val x = 300f
        val y = 500f
        val down = maxOf(SystemClock.uptimeMillis(), lastTouch + 1000)
        var time = down
        view.dispatchTouchEvent(MotionEvent.obtain(down, time, MotionEvent.ACTION_DOWN, x, y, 0))
        for (step in 1..steps) {
            time += stepMillis
            view.dispatchTouchEvent(MotionEvent.obtain(down, time, MotionEvent.ACTION_MOVE, x + dx * step, y, 0))
            shadowOf(Looper.getMainLooper()).idle()
        }
        if (lift) view.dispatchTouchEvent(MotionEvent.obtain(down, time, MotionEvent.ACTION_UP, x + dx * steps, y, 0))
        lastTouch = time
        lastDown = down
    }

    /** Where a section's content is drawn, unclipped by the twist's edges. */
    private fun Seen.shown(section: Int): Rect = content.getValue(section).let { Rect(it.positionInRoot(), it.size.toSize()) }

    /** The same, cut to what shows. */
    private fun Seen.visible(section: Int): Rect = content.getValue(section).boundsInRoot()

    @Test
    fun aPullMovesOnlyTheSectionInViewLessThanTheFingerAndAShortSlowOneSettlesBack() {
        val (controller, seen) = compose()
        try {
            val rest = seen.shown(0)
            seen.composed.clear()
            drag(controller, dx = -15f, steps = 4, stepMillis = 100, lift = false)
            settle(controller, millis = 50)
            val pulled = seen.shown(0)
            assertTrue("moved left, by ${rest.left - pulled.left}", rest.left - pulled.left > 10f)
            // The finger moved 60 pixels; the edge's curve gives at most half of that.
            assertTrue("less than half the finger", rest.left - pulled.left <= 0.5f * 60f + 0.5f)
            assertEquals("its size kept", rest.width, pulled.width, 0.5f)
            assertEquals(0, seen.pivot.section)
            // No neighbour is brought in to show beside it.
            assertFalse("the next section stayed out", 1 in seen.composed)
            assertFalse("the one before stayed out", 2 in seen.composed)
            // Let go there: short of the break, and slow.
            val view = controller.get().window.decorView
            view.dispatchTouchEvent(MotionEvent.obtain(lastDown, lastTouch + 100, MotionEvent.ACTION_UP, 240f, 500f, 0))
            settle(controller)
            assertEquals(0, seen.pivot.settledSection)
            assertEquals(rest.left, seen.shown(0).left, 0.5f)
            assertEquals(0f, seen.pivot.held, 0f)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun aLongPullLetGoChangesSectionWithTheTimedMoveAndSettlesInPlace() {
        val (controller, seen) = compose()
        try {
            val rest = seen.shown(0)
            drag(controller, dx = -20f, steps = 12, stepMillis = 100, lift = true)
            settle(controller)
            assertEquals(1, seen.pivot.settledSection)
            assertEquals(0f, seen.pivot.held, 0f)
            assertEquals(rest.left, seen.shown(1).left, 0.5f)
            // And the other way, back to the first.
            drag(controller, dx = 20f, steps = 12, stepMillis = 100, lift = true)
            settle(controller)
            assertEquals(0, seen.pivot.settledSection)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun aShortFlickChangesSection() {
        val (controller, seen) = compose()
        try {
            drag(controller, dx = 8f, steps = 8, stepMillis = 4, lift = true)
            settle(controller)
            // Rightward goes back, round to the last.
            assertEquals(2, seen.pivot.settledSection)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun twoFlicksQuickerThanAChangeGoTwoSections() {
        val (controller, seen) = compose()
        try {
            val start = seen.pivot.pager.currentPage
            drag(controller, dx = -8f, steps = 8, stepMillis = 4, lift = true)
            // Well inside the change's 14 frames, the next flick lands on the section arriving.
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(80))
            assertTrue("the first change still running", seen.pivot.pager.isScrollInProgress)
            drag(controller, dx = -8f, steps = 8, stepMillis = 4, lift = false)
            frame(controller)
            // Letting go hands both pulls on: the section sent away first is still easing out
            // in view, and neither it nor the one now sent away moves at that moment beyond what
            // its own easing out moves it (the test's clock runs on a little as the finger lifts).
            val pager = seen.pivot.pager
            val place = pager.currentPage + pager.currentPageOffsetFraction
            val first = seen.shown(0).left
            val second = seen.shown(1).left
            val firstOff = seen.pivot.leaving(start)
            val secondOff = seen.pivot.held + seen.pivot.leaving(start + 1)
            assertTrue("the first is still easing out", firstOff != 0f)
            val view = controller.get().window.decorView
            view.dispatchTouchEvent(MotionEvent.obtain(lastDown, lastTouch, MotionEvent.ACTION_UP, 300f - 64f, 500f, 0))
            frame(controller)
            assertEquals("the pages have not moved yet", place, pager.currentPage + pager.currentPageOffsetFraction, 0.0001f)
            assertTrue("the first still easing out", seen.pivot.leaving(start) != 0f)
            assertEquals("the first section sent away moves only by its easing", first + seen.pivot.leaving(start) - firstOff, seen.shown(0).left, 0.5f)
            assertEquals(0f, seen.pivot.held, 0f)
            assertEquals("the second section sent away moves only by its easing", second + seen.pivot.leaving(start + 1) - secondOff, seen.shown(1).left, 0.5f)
            assertTrue("and has hardly begun to", abs(seen.pivot.leaving(start + 1) - secondOff) < abs(secondOff) / 2f)
            settle(controller)
            assertEquals(2, seen.pivot.settledSection)
            assertEquals(0f, seen.pivot.held, 0f)
            assertFalse(seen.pivot.anyLeaving)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    /**
     * A change from rest brings the section on the right in on its own curve; one started part
     * way (the strip let go mid-drag) keeps the curve the section was already drawn on.
     */
    @Test
    fun onlyAChangeFromRestBringsASectionInOnItsOwnCurve() {
        val (controller, seen) = compose()
        try {
            val start = seen.pivot.pager.currentPage
            screen.launch { seen.pivot.toPage(start + 1) }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
            assertEquals(start + 1, seen.pivot.arrival?.page)
            settle(controller)
            assertEquals(null, seen.pivot.arrival)
            screen.launch { seen.pivot.pager.scrollToPage(start + 1, 0.4f) }
            settle(controller)
            screen.launch { seen.pivot.toPage(start + 2) }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
            assertEquals(null, seen.pivot.arrival)
            settle(controller)
            assertEquals(start + 2, seen.pivot.pager.currentPage)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    /**
     * Grabbing the strip while a slow-start section is on its way in stops the change where it
     * is; the section stays exactly where it was shown, and the change the strip lets go to
     * carries it on from there without a jump back.
     */
    @Test
    fun aSlowStartArrivalCutShortByTheStripStaysWhereItWas() {
        val (controller, seen) = compose { if (it == 1) SectionMoves.SlowStart else SectionMoves.Standard }
        try {
            val rest = seen.shown(0).left
            val start = seen.pivot.pager.currentPage
            screen.launch { seen.pivot.toPage(start + 1) }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(80))
            frame(controller)
            val away = start + 1 - seen.pivot.pager.currentPage - seen.pivot.pager.currentPageOffsetFraction
            assertTrue("part way in: $away", away > 0.05f && away < 0.95f)
            val before = seen.shown(1).left
            // The strip takes the pages as a finger goes down on it, as its drag does.
            screen.launch { seen.pivot.pager.scroll(MutatePriority.UserInput) { } }
            frame(controller)
            assertFalse(seen.pivot.pager.isScrollInProgress)
            assertEquals(away, seen.pivot.arrival?.cutAt ?: Float.NaN, 0.0001f)
            assertEquals("stays where it was shown", before, seen.shown(1).left, 0.5f)
            // Let go, the strip's change carries it on toward its place without turning back.
            screen.launch { seen.pivot.toPage(start + 1) }
            var last = before
            repeat(20) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                frame(controller)
                val now = seen.shown(1).left
                assertTrue("moving in, $now after $last", now <= last + 0.5f)
                last = now
            }
            settle(controller)
            assertEquals(rest, seen.shown(1).left, 0.5f)
            assertEquals(null, seen.pivot.arrival)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    /**
     * A name tapped while a finger holds the content: the twist sets off for that section, the
     * pull left on the old one eases out with it, and the finger goes on to pull the new one.
     */
    @Test
    fun aChangeStartedUnderAHeldPullMovesThePullToTheArrivingSection() {
        val (controller, seen) = compose()
        try {
            val start = seen.pivot.pager.currentPage
            drag(controller, dx = -5f, steps = 4, stepMillis = 100, lift = false)
            frame(controller)
            val pulled = seen.pivot.held
            assertTrue("pulled: $pulled", pulled < 0f)
            assertEquals(start, seen.pivot.heldPage)
            screen.launch { seen.pivot.toPage(start + 1) }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
            frame(controller)
            // The finger moves on a little.
            val view = controller.get().window.decorView
            view.dispatchTouchEvent(MotionEvent.obtain(lastDown, lastTouch + 100, MotionEvent.ACTION_MOVE, 300f - 25f, 500f, 0))
            frame(controller)
            assertEquals("the pull is on the arriving section", start + 1, seen.pivot.heldPage)
            assertTrue("the old pull eases out", seen.pivot.leaving(start) != 0f)
            assertTrue("and was not added to by the finger", abs(seen.pivot.leaving(start)) <= abs(pulled) + 0.01f)
            view.dispatchTouchEvent(MotionEvent.obtain(lastDown, lastTouch + 400, MotionEvent.ACTION_UP, 300f - 25f, 500f, 0))
            settle(controller)
            assertEquals(1, seen.pivot.settledSection)
            assertEquals(0f, seen.pivot.held, 0f)
            assertFalse(seen.pivot.anyLeaving)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    /**
     * A name tapped while a finger holds the content past the break, then the finger lifted
     * without moving again: the twist goes to the tapped section and no further, and the pull
     * left on the old section eases out from where it stood.
     */
    @Test
    fun aStillFingerLetGoAfterANameIsTappedLandsOnThatSection() {
        val (controller, seen) = compose()
        try {
            val start = seen.pivot.pager.currentPage
            drag(controller, dx = -20f, steps = 12, stepMillis = 100, lift = false)
            frame(controller)
            val pulled = seen.pivot.held
            assertTrue("pulled: $pulled", pulled < 0f)
            assertEquals(start, seen.pivot.heldPage)
            screen.launch { seen.pivot.toPage(start + 1) }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
            frame(controller)
            // Nothing has moved the pull yet: it still stands on the section being left.
            assertEquals(start, seen.pivot.heldPage)
            assertEquals(pulled, seen.pivot.held, 0.01f)
            // The finger lifts where it last was, well after its last move.
            val view = controller.get().window.decorView
            view.dispatchTouchEvent(MotionEvent.obtain(lastDown, lastTouch + 400, MotionEvent.ACTION_UP, 300f - 20f * 12, 500f, 0))
            frame(controller)
            assertEquals("the pull is on the arriving section", start + 1, seen.pivot.heldPage)
            assertEquals("which nothing has pulled", 0f, seen.pivot.held, 0f)
            // The old pull eases out from exactly where the finger left it, so nothing jumps.
            val easing = seen.pivot.leaving(start)
            assertTrue("eases out from $easing, held at $pulled", easing < 0f && abs(easing) <= abs(pulled) + 0.01f && abs(easing) >= abs(pulled) * 0.9f)
            settle(controller)
            assertEquals(1, seen.pivot.settledSection)
            assertEquals(start + 1, seen.pivot.pager.settledPage)
            assertEquals(0f, seen.pivot.held, 0f)
            assertFalse(seen.pivot.anyLeaving)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    /** Two steps asked for while the first change still runs go two sections, as two flicks do. */
    @Test
    fun aSecondStepDuringAChangeGoesOneFurther() {
        val (controller, seen) = compose()
        try {
            screen.launch { seen.pivot.stepBy(1) }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
            frame(controller)
            screen.launch { seen.pivot.stepBy(1) }
            settle(controller)
            assertEquals(2, seen.pivot.settledSection)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun aLongPullFlickedBackIsCalledOff() {
        val (controller, seen) = compose()
        try {
            val rest = seen.shown(0)
            drag(controller, dx = -20f, steps = 12, stepMillis = 100, lift = false)
            settle(controller, millis = 50)
            assertTrue("pulled past the break", rest.left - seen.shown(0).left > 20f)
            // Then a quick move back the other way before letting go.
            val view = controller.get().window.decorView
            var time = lastTouch
            var x = 300f - 20f * 12
            repeat(6) {
                time += 4
                x += 10f
                view.dispatchTouchEvent(MotionEvent.obtain(lastDown, time, MotionEvent.ACTION_MOVE, x, 500f, 0))
                shadowOf(Looper.getMainLooper()).idle()
            }
            view.dispatchTouchEvent(MotionEvent.obtain(lastDown, time, MotionEvent.ACTION_UP, x, 500f, 0))
            settle(controller)
            assertEquals(0, seen.pivot.settledSection)
            assertEquals(rest.left, seen.shown(0).left, 0.5f)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun onAReturnTheStripFadesUpInPlaceWhileTheSectionSettlesFromInFront() {
        val (controller, seen) = compose()
        try {
            val stripRest = stripBounds(controller)
            val contentRest = seen.visible(0)
            seen.transition.value = TransitionScope(Phase.EnterBack, { 0.5f }, screenWidthPx = 411f, screenHeightPx = 891f)
            settle(controller, millis = 50)
            // The section is drawn larger, still on its way back from in front of the glass ...
            assertTrue("content in depth: ${seen.visible(0)} vs $contentRest", seen.visible(0).width > contentRest.width + 1f)
            // ... while the strip stands exactly where it rests.
            assertEquals(stripRest, stripBounds(controller))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    /** Where the name in view stands, as drawn. */
    private fun stripBounds(controller: ActivityController<ComponentActivity>): Rect {
        val root = (findRoot(controller.get().window.decorView) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode
        fun walk(node: SemanticsNode): SemanticsNode? =
            if (node.config.getOrNull(SemanticsProperties.Role) == Role.Tab) node else node.children.firstNotNullOfOrNull(::walk)
        return walk(root)!!.boundsInRoot
    }

    private fun findRoot(view: View): View? = when {
        view is ViewRootForTest -> view
        view is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findRoot(view.getChildAt(it)) }
        else -> null
    }
}
