package io.github.xerootg.gemstone.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * A looping twist composed for real: a page that moves it by itself lands on the section it
 * asks for, the way round is the short one, and each section keeps what it held whichever way
 * round it is come back to.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
class GemPivotTest {
    private class Seen {
        lateinit var pivot: PivotState
        lateinit var recomposer: Recomposer
        lateinit var tabs: MutableState<List<String>>
        val focus = FocusRequester()
        var focused = false

        // What each section was first given, by section: a section that kept its state shows
        // the same mark each time it is composed again.
        val marks = mutableMapOf<Int, MutableList<Int>>()
        var nextMark = 0
    }

    private fun settle(controller: ActivityController<ComponentActivity>) {
        repeat(3) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            val view = controller.get().window.decorView
            view.draw(Canvas(Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)))
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun compose(tabs: List<String>, field: Boolean = false): Pair<ActivityController<ComponentActivity>, Seen> {
        val seen = Seen()
        seen.tabs = mutableStateOf(tabs)
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val recomposer = Recomposer(Dispatchers.Main + Frames)
        CoroutineScope(Dispatchers.Main + Frames).launch { recomposer.runRecomposeAndApplyChanges() }
        seen.recomposer = recomposer
        controller.get().setContent(recomposer) {
            seen.pivot = rememberPivotState { seen.tabs.value.size }
            Box(Modifier.fillMaxSize()) {
                GemPivot(seen.tabs.value, pivot = seen.pivot) { section ->
                    val mark = rememberSaveable { seen.nextMark++ }
                    val marks = seen.marks.getOrPut(section) { mutableListOf() }
                    if (marks.lastOrNull() != mark) marks += mark
                    if (field && section == 0) {
                        val text = rememberSaveable { mutableStateOf("") }
                        BasicTextField(
                            text.value,
                            { text.value = it },
                            Modifier.focusRequester(seen.focus).onFocusChanged { seen.focused = it.isFocused },
                        )
                    }
                }
            }
        }
        settle(controller)
        return controller to seen
    }

    /**
     * Frames a sixtieth of a second apart, kept by the main thread's queue. Under Robolectric the
     * screen's own frame clock stops ticking for every test after the first in a process, so the
     * composition here runs on its own recomposer that keeps this clock, and so do the moves.
     */
    private object Frames : MonotonicFrameClock {
        private var time = 0L

        override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
            delay(16)
            time += 16_666_667L
            return onFrame(time)
        }
    }

    private fun move(controller: ActivityController<ComponentActivity>, seen: Seen, to: suspend PivotState.() -> Unit) {
        CoroutineScope(Dispatchers.Main + Frames).launch { seen.pivot.to() }
        settle(controller)
    }

    @Test
    fun aPageThatMovesTheTwistItselfLandsOnTheSectionItAsksFor() {
        val (controller, seen) = compose(listOf("day", "agenda", "to-do", "lists"))
        try {
            assertEquals(0, seen.pivot.section)
            move(controller, seen) { scrollTo(2) }
            assertEquals(2, seen.pivot.section)
            assertEquals(2, seen.pivot.settledSection)
            assertTrue(2 in seen.marks)
            // From the first, the last is one back.
            move(controller, seen) { scrollTo(0) }
            val before = seen.pivot.pager.currentPage
            move(controller, seen) { animateTo(3) }
            assertEquals(3, seen.pivot.section)
            assertEquals(before - 1, seen.pivot.pager.currentPage)
        } finally {
            controller.pause().stop().destroy()
            seen.recomposer.cancel()
        }
    }

    @Test
    fun eachSectionKeepsWhatItHeldGoingRoundTheLoop() {
        val (controller, seen) = compose(listOf("new", "apps", "more"))
        try {
            val start = seen.pivot.pager.currentPage
            val first = seen.marks.getValue(0).single()
            // Right round, on past the last section, to the first again: a page one lap on.
            for (step in 1..3) {
                move(controller, seen) { toPage(start + step) }
            }
            assertEquals(start + 3, seen.pivot.pager.currentPage)
            assertEquals(0, seen.pivot.section)
            assertEquals(listOf(first), seen.marks.getValue(0))
            // And back past the first to the last, which kept its own.
            val last = seen.marks.getValue(2).single()
            move(controller, seen) { toPage(start + 2) }
            move(controller, seen) { toPage(start + 1) }
            move(controller, seen) { toPage(start) }
            move(controller, seen) { toPage(start - 1) }
            assertEquals(2, seen.pivot.section)
            assertEquals(listOf(last), seen.marks.getValue(2))
        } finally {
            controller.pause().stop().destroy()
            seen.recomposer.cancel()
        }
    }

    @Test
    fun withTwoSectionsBothWaysLeadToTheOther() {
        val (controller, seen) = compose(listOf("new", "apps"))
        try {
            val start = seen.pivot.pager.currentPage
            move(controller, seen) { toPage(start - 1) }
            assertEquals(1, seen.pivot.section)
            move(controller, seen) { toPage(start - 2) }
            assertEquals(0, seen.pivot.section)
            move(controller, seen) { toPage(start - 1) }
            move(controller, seen) { toPage(start) }
            move(controller, seen) { toPage(start + 1) }
            assertEquals(1, seen.pivot.section)
            assertEquals(1, seen.marks.getValue(0).distinct().size)
            assertEquals(1, seen.marks.getValue(1).distinct().size)
        } finally {
            controller.pause().stop().destroy()
            seen.recomposer.cancel()
        }
    }

    @Test
    fun oneSectionStaysPut() {
        val (controller, seen) = compose(listOf("all"))
        try {
            assertEquals(1, seen.pivot.pager.pageCount)
            move(controller, seen) { animateTo(0) }
            move(controller, seen) { toPage(1) }
            assertEquals(0, seen.pivot.pager.currentPage)
            assertEquals(0, seen.pivot.section)
            // Its one name is a selected tab, with no way on or back offered.
            val tab = tabs(controller).single()
            assertEquals(true, tab.config.getOrNull(SemanticsProperties.Selected))
            assertEquals(null, tab.config.getOrNull(SemanticsActions.CustomActions))
        } finally {
            controller.pause().stop().destroy()
            seen.recomposer.cancel()
        }
    }

    @Test
    fun screenReadersHearEachSectionOnceAsATabWithWaysOnAndBack() {
        val (controller, seen) = compose(listOf("artists", "albums", "songs"))
        try {
            move(controller, seen) { scrollTo(2) }
            val tabs = tabs(controller)
            assertEquals(listOf("songs", "artists", "albums"), tabs.map { it.text() })
            assertEquals(listOf(true, false, false), tabs.map { it.config.getOrNull(SemanticsProperties.Selected) })
            val actions = tabs.first().config.getOrNull(SemanticsActions.CustomActions).orEmpty()
            assertEquals(listOf("next section", "previous section"), actions.map { it.label })
            // On from the last section is the first.
            actions.first().action()
            settle(controller)
            assertEquals(0, seen.pivot.section)
            tabs(controller).last().config.getOrNull(SemanticsActions.CustomActions).orEmpty().last().action()
            settle(controller)
            assertEquals(2, seen.pivot.section)
        } finally {
            controller.pause().stop().destroy()
            seen.recomposer.cancel()
        }
    }

    @Test
    fun growingFromOneSectionWithAFocusedFieldKeepsTheSectionAndWhatItHeld() {
        val (controller, seen) = compose(listOf("all"), field = true)
        try {
            val first = seen.marks.getValue(0).single()
            seen.focus.requestFocus()
            settle(controller)
            assertTrue(seen.focused)
            // The twist sat on its one page, at the very start of the row; with more sections it
            // moves to the middle lap, while the field's page is still laid out where it was.
            seen.tabs.value = listOf("all", "new", "more")
            settle(controller)
            assertEquals(0, seen.pivot.section)
            assertTrue(PivotLoop.nearMiddle(seen.pivot.pager.currentPage, 3))
            assertEquals(listOf(first), seen.marks.getValue(0))
            // Round the new loop and back, still the same.
            val start = seen.pivot.pager.currentPage
            move(controller, seen) { toPage(start - 1) }
            move(controller, seen) { toPage(start - 2) }
            move(controller, seen) { toPage(start - 3) }
            assertEquals(0, seen.pivot.section)
            assertEquals(listOf(first), seen.marks.getValue(0))
        } finally {
            controller.pause().stop().destroy()
            seen.recomposer.cancel()
        }
    }

    @Test
    fun aChangeInTheSectionsKeepsTheSectionInView() {
        val (controller, seen) = compose(listOf("albums", "artists", "songs"))
        try {
            // A lap and one on, so the page no longer reads as the same section against any count.
            val start = seen.pivot.pager.currentPage
            move(controller, seen) { toPage(start + 4) }
            assertEquals(1, seen.pivot.section)
            // A section added at the end.
            seen.tabs.value = listOf("albums", "artists", "songs", "apps")
            settle(controller)
            assertEquals(1, seen.pivot.section)
            assertEquals(1, seen.pivot.settledSection)
            // And taken away again, from further round.
            move(controller, seen) { animateTo(2) }
            assertEquals(2, seen.pivot.section)
            seen.tabs.value = listOf("albums", "artists", "songs")
            settle(controller)
            assertEquals(2, seen.pivot.section)
            // A section that goes while in view leaves the twist on the last one there is.
            seen.tabs.value = listOf("albums", "artists")
            settle(controller)
            assertEquals(1, seen.pivot.section)
            assertTrue(PivotLoop.nearMiddle(seen.pivot.pager.currentPage, 2))
            // Growing back keeps the one it was left on.
            seen.tabs.value = listOf("albums", "artists", "songs")
            settle(controller)
            assertEquals(1, seen.pivot.section)
            // A section added before the one in view moves it along with it.
            seen.tabs.value = listOf("albums", "playlists", "artists", "songs")
            settle(controller)
            assertEquals(2, seen.pivot.section)
            assertEquals(2, seen.pivot.settledSection)
        } finally {
            controller.pause().stop().destroy()
            seen.recomposer.cancel()
        }
    }

    @Test
    fun aDragUnderWayWhenTheSectionsChangeWinsAndTheyAreStillHeldAfter() {
        val (controller, seen) = compose(listOf("albums", "artists", "songs"))
        try {
            val start = seen.pivot.pager.currentPage
            move(controller, seen) { toPage(start + 4) }
            assertEquals(1, seen.pivot.section)
            // A finger holds the pages while a section is added, so the twist is not moved under it.
            val drag = CoroutineScope(Dispatchers.Main + Frames).launch {
                seen.pivot.pager.scroll(MutatePriority.UserInput) { awaitCancellation() }
            }
            settle(controller)
            seen.tabs.value = listOf("albums", "artists", "songs", "apps")
            settle(controller)
            assertEquals(start + 4, seen.pivot.pager.currentPage)
            val shown = seen.pivot.section
            drag.cancel()
            settle(controller)
            // Once it lets go, the next change is held by what is shown.
            val names = listOf("albums", "artists", "songs", "apps")
            seen.tabs.value = listOf("new") + names
            settle(controller)
            assertEquals(shown + 1, seen.pivot.section)
            assertEquals(shown + 1, seen.pivot.settledSection)
        } finally {
            controller.pause().stop().destroy()
            seen.recomposer.cancel()
        }
    }

    @Test
    fun aTwistLeftAtTheStartOfTheRowStillReachesTheSectionAskedFor() {
        // A twist that sat on page 0 with one section and has grown to three, laid out on its
        // own so nothing moves it back to the middle first.
        val pivot = PivotState(PagerState(0) { PivotLoop.pageCount(3) }) { 3 }
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val recomposer = Recomposer(Dispatchers.Main + Frames)
        CoroutineScope(Dispatchers.Main + Frames).launch { recomposer.runRecomposeAndApplyChanges() }
        try {
            controller.get().setContent(recomposer) {
                HorizontalPager(pivot.pager, Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize()) }
            }
            settle(controller)
            CoroutineScope(Dispatchers.Main + Frames).launch { pivot.scrollTo(2) }
            settle(controller)
            assertEquals(2, pivot.section)
            assertTrue(PivotLoop.nearMiddle(pivot.pager.currentPage, 3))
        } finally {
            controller.pause().stop().destroy()
            recomposer.cancel()
        }
    }

    @Test
    fun noSectionsOfferNoTabs() {
        val (controller, seen) = compose(emptyList())
        try {
            assertEquals(0, seen.pivot.pager.pageCount)
            assertEquals(emptyList<SemanticsNode>(), tabs(controller))
        } finally {
            controller.pause().stop().destroy()
            seen.recomposer.cancel()
        }
    }

    private fun SemanticsNode.text(): String =
        (config.getOrNull(SemanticsProperties.Text).orEmpty() + children.flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() })
            .joinToString("", transform = AnnotatedString::text)

    /** The strip's tabs, in the order screen readers come to them. */
    private fun tabs(controller: ActivityController<ComponentActivity>): List<SemanticsNode> {
        val root = (findRoot(controller.get().window.decorView) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode
        val found = mutableListOf<SemanticsNode>()
        fun walk(node: SemanticsNode) {
            if (node.config.getOrNull(SemanticsProperties.Role) == Role.Tab) found += node
            node.children.forEach(::walk)
        }
        walk(root)
        return found
    }

    private fun findRoot(view: View): View? = when {
        view is ViewRootForTest -> view
        view is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findRoot(view.getChildAt(it)) }
        else -> null
    }
}
