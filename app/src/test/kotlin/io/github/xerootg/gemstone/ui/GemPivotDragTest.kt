package io.github.xerootg.gemstone.ui

import android.app.Application
import android.view.ViewConfiguration
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import io.github.xerootg.gemstone.TestFinger
import io.github.xerootg.gemstone.TestRecomposer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * The twist's names dragged with a finger: the names keep up with it whatever their widths, a
 * drag let go fast enough carries on one section its way (round the seam too) and a slower one
 * comes to rest on the nearer, and a drag that starts on a name is not also a tap on it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GemPivotDragTest {
    @get:Rule
    val screen = TestRecomposer()

    private class Twist(val controller: ActivityController<ComponentActivity>) {
        lateinit var pivot: PivotState
        val finger = TestFinger(controller.get().window.decorView)
        val width get() = controller.get().window.decorView.width

        /** How fast, in pixels a second, a drag must be let go to carry on: the strip's 264 units of the canvas's 272. */
        val fling get() = width * 264f / 272f
        val slop get() = ViewConfiguration.get(controller.get()).scaledTouchSlop

        fun left(name: String): Float = tabNamed(controller, name).boundsInWindow.left
        fun middle(name: String) = tabNamed(controller, name).boundsInWindow.center

        fun settle() = settleScreen(controller)
    }

    private fun compose(tabs: List<String>, test: Twist.() -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val twist = Twist(controller)
        try {
            controller.get().setContent(screen.recomposer) {
                twist.pivot = rememberPivotState { tabs.size }
                Box(Modifier.fillMaxSize()) { GemPivot(tabs, pivot = twist.pivot) { } }
            }
            twist.settle()
            twist.test()
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun theNamesKeepUpWithTheFingerAcrossNamesOfUnequalWidth() = compose(listOf("a", "wonderful", "mid", "zz")) {
        val start = left("a")
        val first = left("wonderful") - start
        val second = left("mid") - left("wonderful")
        assertTrue("the names differ enough in width to tell apart", second > first * 2)
        val on = middle("mid")
        finger.down(on.x, on.y)
        // Past the touch slop first, so from here on every pixel of the finger is a drag.
        finger.moveBy(-(slop + 2f), 3)
        drawScreen(controller)
        // Across the narrow name and on into the wide one, in steps: the last name keeps exactly
        // as far from the finger all the way, so the names move as far as the finger does.
        val across = first + second * 0.3f
        var was = left("zz")
        repeat(8) {
            finger.moveBy(-across / 8)
            drawScreen(controller)
            val now = left("zz")
            assertEquals(-across / 8, now - was, 1.5f)
            was = now
        }
        // Let go still: the nearer section, the wide name, comes to rest at the strip's start.
        finger.hold(300)
        finger.up()
        settle()
        assertEquals(1, pivot.section)
        assertEquals(start, left("wonderful"), 1f)
    }

    @Test
    fun aFastDragCarriesOnOneSectionAndASlowOneComesBack() = compose(listOf("albums", "artists", "songs", "genres")) {
        val distance = shortDrag()
        assertShort(distance)
        // The same short way each time: let go fast it carries on, slow it comes back.
        drag(from = "albums", by = -distance, speed = 2f)
        assertEquals(1, pivot.section)
        drag(from = "artists", by = -distance, speed = 0.3f)
        assertEquals(1, pivot.section)
        drag(from = "artists", by = distance, speed = 2f)
        assertEquals(0, pivot.section)
        drag(from = "albums", by = distance, speed = 0.3f)
        assertEquals(0, pivot.section)
        // A little over the threshold is enough.
        drag(from = "albums", by = -distance, speed = 1.25f)
        assertEquals(1, pivot.section)
    }

    @Test
    fun aFastDragCarriesOnRoundTheSeamBothWays() = compose(listOf("albums", "artists", "songs", "genres")) {
        val distance = shortDrag()
        assertShort(distance)
        // Back from the first is the last.
        drag(from = "albums", by = distance, speed = 2f)
        assertEquals(3, pivot.section)
        // And on from the last is the first.
        drag(from = "genres", by = -distance, speed = 2f)
        assertEquals(0, pivot.section)
        // Just below the threshold it stays put either way.
        drag(from = "albums", by = distance, speed = 0.8f)
        assertEquals(0, pivot.section)
        drag(from = "albums", by = -distance, speed = 0.8f)
        assertEquals(0, pivot.section)
    }

    @Test
    fun aDragThatStartsOnANameIsNotATapOnIt() = compose(listOf("albums", "artists", "songs", "genres")) {
        val on = middle("songs")
        finger.down(on.x, on.y)
        finger.moveBy(-(slop + 10f), 10)
        finger.hold(300)
        finger.up()
        settle()
        assertEquals(0, pivot.section)
        // A tap on the same name does go there.
        val again = middle("songs")
        finger.tap(again.x, again.y)
        settle()
        assertEquals(2, pivot.section)
    }

    /** A drag a little past the touch slop: short enough that only its speed can carry it on. */
    private fun Twist.shortDrag(): Float = slop + 24f

    /**
     * That a fast drag of [distance], with the step its lift adds, stays short of half a name,
     * so letting it go slowly would bring it back. The names are all about as wide as "albums".
     */
    private fun Twist.assertShort(distance: Float) {
        val lift = fling * 2f / 60f
        assertTrue("the drag stays short of half a name", distance + lift < (left("artists") - left("albums")) / 2)
    }

    /**
     * Drags the strip from the middle of the name [from] by [by] pixels at [speed] times the
     * speed that carries on to the next section, lets go while still moving, and lets it settle.
     */
    private fun Twist.drag(from: String, by: Float, speed: Float) {
        // The move's whole time sets its speed, so it is not rounded to whole frames.
        val millis = (abs(by) * 1000f / (fling * speed)).roundToLong()
        assertEquals("the drag goes at the speed asked", speed, abs(by) * 1000f / millis / fling, speed * 0.02f)
        val frames = (millis / 16).toInt().coerceAtLeast(3)
        val on = middle(from)
        finger.down(on.x, on.y)
        finger.moveBy(by, frames, millis)
        finger.up()
        settle()
    }
}
