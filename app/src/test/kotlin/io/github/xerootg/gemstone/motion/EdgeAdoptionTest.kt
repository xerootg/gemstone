package io.github.xerootg.gemstone.motion

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import java.io.File
import java.time.Duration

/**
 * The launcher's edge reaches every kind of scroller from the root alone: pulled past its end, a
 * column, a list, a grid and a pager each move their content whole, keeping its size, and bring
 * it back once let go. A pager given the launcher's release lands by the release rule.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
class EdgeAdoptionTest {
    private class Seen {
        var first: LayoutCoordinates? = null
        var pager: PagerState? = null
        lateinit var recomposer: Recomposer
    }

    /** Frames a sixtieth of a second apart on the main thread's queue; see GemPivotTest. */
    private object Frames : MonotonicFrameClock {
        private var time = 0L

        override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
            delay(16)
            time += 16_666_667L
            return onFrame(time)
        }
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

    private fun compose(content: @Composable (Seen) -> Unit): Pair<ActivityController<ComponentActivity>, Seen> {
        val seen = Seen()
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val recomposer = Recomposer(Dispatchers.Main + Frames)
        CoroutineScope(Dispatchers.Main + Frames).launch { recomposer.runRecomposeAndApplyChanges() }
        seen.recomposer = recomposer
        controller.get().setContent(recomposer) {
            CompositionLocalProvider(LocalOverscrollFactory provides GemOverscrollFactory()) {
                Box(Modifier.fillMaxSize()) { content(seen) }
            }
        }
        settle(controller)
        return controller to seen
    }

    private var lastTouch = 0L

    private fun Modifier.first(seen: Seen) = onGloballyPositioned { seen.first = it }

    /** A finger put down at ([x], [y]) and moved [steps] times by ([dx], [dy]), [stepMillis] apart. */
    private fun drag(controller: ActivityController<ComponentActivity>, x: Float, y: Float, dx: Float, dy: Float, steps: Int, stepMillis: Long, lift: Boolean) {
        val view = controller.get().window.decorView
        // After the last touch, so a second drag never reads as part of the one before.
        val down = maxOf(SystemClock.uptimeMillis(), lastTouch + 1000)
        var time = down
        view.dispatchTouchEvent(MotionEvent.obtain(down, time, MotionEvent.ACTION_DOWN, x, y, 0))
        for (step in 1..steps) {
            time += stepMillis
            view.dispatchTouchEvent(MotionEvent.obtain(down, time, MotionEvent.ACTION_MOVE, x + dx * step, y + dy * step, 0))
            shadowOf(Looper.getMainLooper()).idle()
        }
        if (lift) view.dispatchTouchEvent(MotionEvent.obtain(down, time, MotionEvent.ACTION_UP, x + dx * steps, y + dy * steps, 0))
        lastTouch = time
    }

    /** Pulls the content past its top, checks it moved whole, lets go and checks it came back. */
    private fun pullsWhole(content: @Composable (Seen) -> Unit) {
        val (controller, seen) = compose(content)
        try {
            val rest = seen.first!!.positionInRoot()
            val size = seen.first!!.size
            drag(controller, 200f, 300f, 0f, 20f, steps = 15, stepMillis = 40, lift = false)
            settle(controller, millis = 50)
            val pulled = seen.first!!.positionInRoot()
            assertTrue("moved down past its top, by ${pulled.y - rest.y}", pulled.y - rest.y > 20f)
            assertTrue("less than the finger", pulled.y - rest.y < 300f)
            assertEquals("not sideways", rest.x, pulled.x, 0.5f)
            assertEquals("its size kept", size, seen.first!!.size)
            val view = controller.get().window.decorView
            val now = SystemClock.uptimeMillis()
            view.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, 200f, 600f, 0))
            settle(controller)
            assertEquals("back at its top", rest.y, seen.first!!.positionInRoot().y, 0.5f)
        } finally {
            controller.pause().stop().destroy()
            seen.recomposer.cancel()
        }
    }

    @Composable
    private fun Row(seen: Seen, index: Int) {
        Box(Modifier.fillMaxWidth().height(80.dp).then(if (index == 0) Modifier.first(seen) else Modifier))
    }

    @Test
    fun aScrollingColumnMovesWhole() = pullsWhole { seen ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            for (index in 0 until 30) Row(seen, index)
        }
    }

    @Test
    fun aListMovesWhole() = pullsWhole { seen ->
        LazyColumn(Modifier.fillMaxSize()) { items(30) { Row(seen, it) } }
    }

    @Test
    fun aGridMovesWhole() = pullsWhole { seen ->
        LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize()) { items(30) { Row(seen, it) } }
    }

    private fun pager() = compose { s ->
        val pager = rememberPagerState { 3 }
        s.pager = pager
        HorizontalPager(pager, Modifier.fillMaxSize(), flingBehavior = remember(pager) { gemSnapFling(pager, 1000f) }) { page ->
            Box(Modifier.fillMaxSize().then(if (page == 0) Modifier.first(s) else Modifier))
        }
    }

    @Test
    fun aPagerPulledPastItsFirstPageMovesWholeAndComesBack() {
        val (controller, seen) = pager()
        try {
            val rest = seen.first!!.positionInRoot()
            drag(controller, 200f, 400f, 20f, 0f, steps = 15, stepMillis = 40, lift = false)
            settle(controller, millis = 50)
            val pulled = seen.first!!.positionInRoot()
            assertTrue("moved right past its start", pulled.x - rest.x > 20f)
            assertEquals("not up or down", rest.y, pulled.y, 0.5f)
            val view = controller.get().window.decorView
            val now = SystemClock.uptimeMillis()
            view.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, 500f, 400f, 0))
            settle(controller)
            assertEquals(rest.x, seen.first!!.positionInRoot().x, 0.5f)
            assertEquals(0, seen.pager!!.currentPage)
        } finally {
            controller.pause().stop().destroy()
            seen.recomposer.cancel()
        }
    }

    @Test
    fun aSlowShortReleaseReturnsAndAFlickGoesOn() {
        val (controller, seen) = pager()
        try {
            // A third of the way, slowly: back to the first.
            drag(controller, 380f, 400f, -20f, 0f, steps = 7, stepMillis = 100, lift = true)
            settle(controller)
            assertEquals(0, seen.pager!!.currentPage)
            assertEquals(0f, seen.pager!!.currentPageOffsetFraction, 0.001f)
            // A short quick flick: on to the next.
            drag(controller, 380f, 400f, -8f, 0f, steps = 8, stepMillis = 4, lift = true)
            settle(controller)
            assertEquals(1, seen.pager!!.currentPage)
            assertEquals(0f, seen.pager!!.currentPageOffsetFraction, 0.001f)
        } finally {
            controller.pause().stop().destroy()
            seen.recomposer.cancel()
        }
    }

    /**
     * The edge is provided once, at the root, and nothing in the launcher swaps it for its own
     * or turns it off, so every scroller on every screen has it.
     */
    @Test
    fun theRootProvidesItAndNoScreenOptsOut() {
        val main = File("src/main/kotlin/io/github/xerootg/gemstone")
        assertTrue(File(main, "MainActivity.kt").readText().contains("LocalOverscrollFactory provides GemOverscrollFactory()"))
        val optOuts = main.walkTopDown().filter { it.extension == "kt" }.filter { file ->
            val text = file.readText()
            text.contains("overscrollEffect = null") || text.contains("LocalOverscrollFactory provides null") ||
                (file.name != "Edge.kt" && text.contains(": OverscrollEffect {"))
        }.map { it.name }.toList()
        assertEquals(emptyList<String>(), optOuts)
    }
}
