package io.github.xerootg.gemstone.motion

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import io.github.xerootg.gemstone.TestRecomposer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * A part waiting hidden on a return takes no taps where it is drawn, and leaves taps on what lies
 * beside it alone, even when it sits over that in layout and steps aside by its own movement, as
 * home's menu does next to the open quick list.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
class HiddenInputTest {
    @get:Rule
    val screen = TestRecomposer()

    private val returning = TransitionScope(
        Phase.EnterBack,
        { 0.1f },
        phaseMillis = 300,
        runProgress = { 0.1f },
        runMillis = 600,
        waiting = { true },
    )

    private fun settle() {
        repeat(3) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun tap(controller: ActivityController<ComponentActivity>, x: Float, y: Float) {
        val view = controller.get().window.decorView
        val now = SystemClock.uptimeMillis()
        view.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0))
        view.dispatchTouchEvent(MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, x, y, 0))
        settle()
    }

    @Test
    fun aHiddenPartBlocksOnlyWhereItIsDrawn() {
        var below = 0
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            controller.get().setContent(screen.recomposer) {
                CompositionLocalProvider(LocalTransition provides returning) {
                    Box(Modifier.fillMaxSize()) {
                        // What stays usable beside the hidden part, under it in layout.
                        Box(Modifier.fillMaxSize().clickable { below++ })
                        // Laid out over the whole screen, drawn on its right half only.
                        Box(
                            Modifier.fillMaxSize().gemMotion(
                                Moves(enterBack = Move(Away(opacity = 0.4f))),
                                inner = Modifier.graphicsLayer {
                                    transformOrigin = TransformOrigin(1f, 0.5f)
                                    scaleX = 0.5f
                                    scaleY = 0.5f
                                },
                            ),
                        )
                    }
                }
            }
            settle()
            val view = controller.get().window.decorView
            view.draw(Canvas(Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)))
            val w = view.width.toFloat()
            val h = view.height.toFloat()
            tap(controller, w * 0.25f, h / 2f)
            assertEquals("a tap beside the hidden part lands", 1, below)
            tap(controller, w * 0.75f, h / 2f)
            assertEquals("a tap on the hidden part is swallowed", 1, below)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
