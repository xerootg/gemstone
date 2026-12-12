package io.github.xerootg.gemstone.music

import android.app.Application
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import io.github.xerootg.gemstone.TestRecomposer
import io.github.xerootg.gemstone.ui.gemFlingSpeed
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * The cover's skip is judged on the finger's speed as it lifts: a quick drag that stops and
 * holds before letting go is a slow release. The surface here is wired as the cover's is, a
 * horizontal drag whose release goes through [stripRelease].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
class CoverFlickTest {
    @get:Rule
    val screen = TestRecomposer()

    /** Drags the cover a tenth of the way left, quickly, holds for [holdMillis], lifts, and says which way it skipped. */
    private fun release(holdMillis: Long): Int {
        var skipped: Int? = null
        var width = 0f
        var at = 0f
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            controller.get().setContent(screen.recomposer) {
                val fling = gemFlingSpeed()
                Box(
                    Modifier.fillMaxSize().draggable(
                        rememberDraggableState { at += it / width },
                        Orientation.Horizontal,
                        onDragStopped = { skipped = stripRelease(at, it, fling) },
                    ),
                )
            }
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
            val view = controller.get().window.decorView
            width = view.width.toFloat()
            val step = width / 80f
            val down = SystemClock.uptimeMillis()
            var time = down
            var x = width / 2f
            view.dispatchTouchEvent(MotionEvent.obtain(down, time, MotionEvent.ACTION_DOWN, x, 400f, 0))
            repeat(10) {
                time += 4
                x -= step
                view.dispatchTouchEvent(MotionEvent.obtain(down, time, MotionEvent.ACTION_MOVE, x, 400f, 0))
                shadowOf(Looper.getMainLooper()).idle()
            }
            time += holdMillis
            view.dispatchTouchEvent(MotionEvent.obtain(down, time, MotionEvent.ACTION_UP, x, 400f, 0))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        } finally {
            controller.pause().stop().destroy()
        }
        return checkNotNull(skipped) { "the drag was never let go" }
    }

    @Test
    fun aQuickFlickSkips() {
        assertEquals(1, release(holdMillis = 0))
    }

    @Test
    fun aFlickHeldStillBeforeLiftingStays() {
        assertEquals(0, release(holdMillis = 120))
    }
}
