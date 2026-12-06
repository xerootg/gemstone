package io.github.xerootg.zunelauncher.home

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import io.github.xerootg.zunelauncher.motion.zuneHomeContent
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import kotlin.math.roundToInt

/**
 * Lays home's quick list layers out as real Compose nodes, the way home stacks them, at every
 * stage of the reveal. Home is the phone's home screen, so a layer that cannot be measured must
 * fail here rather than there; a measurement that throws fails the test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class QuickListLayerTest {
    private val screenW = 1080
    private val screenH = 2400
    private val reveals = listOf(0f, 0.05f, 0.3f, 0.5f, 0.7f, 0.99f, 1f)

    private class Sizes {
        var window = IntSize.Zero
        var list = IntSize.Zero
        var rows = IntSize.Zero
    }

    /**
     * Lays the layers out once at the first reveal, then again at each of the others. [host]
     * wraps the stack; with [fixed] the window is held to the screen's size, as home's is, and
     * otherwise takes whatever [host] offers.
     */
    private fun layOut(host: Modifier, fixed: Boolean, check: (Float, Sizes) -> Unit) {
        val reveal = mutableFloatStateOf(reveals.first())
        val sizes = Sizes()
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            controller.get().setContent {
                val density = LocalDensity.current
                val size = if (fixed) {
                    with(density) { Modifier.requiredSize(screenW.toDp(), screenH.toDp()) }
                } else {
                    Modifier.fillMaxSize()
                }
                Box(host) {
                    Box(
                        size
                            .zuneHomeContent()
                            .quickListWindow({ reveal.floatValue }, screenW.toFloat())
                            .onSizeChanged { sizes.window = it },
                    ) {
                        Box(
                            Modifier
                                .onSizeChanged { sizes.list = it }
                                .quickListPlace({ reveal.floatValue }, screenW.toFloat(), screenH.toFloat()),
                        ) {
                            Spacer(Modifier.fillMaxSize().onSizeChanged { sizes.rows = it })
                        }
                    }
                }
            }
            for (r in reveals) {
                reveal.floatValue = r
                // Let the change reach the layout, then draw a frame, which is when Compose
                // measures and lays out what changed.
                Snapshot.sendApplyNotifications()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                val view = controller.get().window.decorView
                view.draw(Canvas(Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)))
                shadowOf(Looper.getMainLooper()).idle()
                check(r, sizes)
            }
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun homesLayersMeasureAtEveryRevealOnAScreen() {
        layOut(Modifier, fixed = true) { r, sizes ->
            assertEquals("window at $r", IntSize(screenW, screenH), sizes.window)
            assertEquals("list at $r", IntSize(screenW, screenH), sizes.list)
            val rows = IntSize((180f * screenW / 272f).roundToInt(), HomeLayers.quickHeight(r, screenH.toFloat()).roundToInt())
            assertEquals("rows at $r", rows, sizes.rows)
        }
    }

    @Test
    fun homesLayersMeasureWhenOfferedUnboundedWidth() {
        layOut(Modifier.wrapContentWidth(Alignment.Start, unbounded = true), fixed = true) { r, sizes ->
            assertEquals("window at $r", IntSize(screenW, screenH), sizes.window)
        }
        layOut(Modifier.wrapContentWidth(Alignment.Start, unbounded = true), fixed = false) { r, sizes ->
            assertEquals("rows at $r", (180f * screenW / 272f).roundToInt(), sizes.rows.width)
        }
    }

    @Test
    fun homesLayersMeasureWhenOfferedUnboundedHeight() {
        layOut(Modifier.wrapContentHeight(Alignment.Top, unbounded = true), fixed = false) { r, sizes ->
            assertEquals("rows at $r", HomeLayers.quickHeight(r, screenH.toFloat()).roundToInt(), sizes.rows.height)
        }
    }
}
