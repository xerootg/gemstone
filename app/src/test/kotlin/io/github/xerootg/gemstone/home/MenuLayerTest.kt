package io.github.xerootg.gemstone.home

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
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
 * Lays home's menu out as real Compose nodes at every stage of the switch: its node stays the
 * screen's size, so the layer scales about the screen's middle, its scrolling window grows as it
 * shrinks so it reaches the foot, and how far it scrolls never changes, so the menu never jumps.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MenuLayerTest {
    private val screenW = 1080
    private val screenH = 2400
    private val reveals = listOf(0f, 0.2f, 0.5f, 0.8f, 1f)

    @Test
    fun theMenusWindowGrowsAsItShrinksAndItsScrollStaysTheSame() {
        val reveal = mutableFloatStateOf(0f)
        var node = IntSize.Zero
        var window = IntSize.Zero
        var scroll: ScrollState? = null
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            controller.get().setContent {
                val density = LocalDensity.current
                val state = rememberScrollState()
                scroll = state
                Box(with(density) { Modifier.requiredSize(screenW.toDp(), screenH.toDp()) }) {
                    Column(
                        Modifier
                            .menuLayer({ reveal.floatValue }, screenW.toFloat())
                            .onSizeChanged { node = it }
                            .menuViewport({ reveal.floatValue }, screenH.toFloat())
                            .onSizeChanged { window = it }
                            .verticalScroll(state)
                            .menuRunOut({ reveal.floatValue }, screenH.toFloat()),
                    ) {
                        Spacer(Modifier.fillMaxWidth().height(with(density) { (screenH * 3).toDp() }))
                    }
                }
            }
            var range: Int? = null
            for (r in reveals) {
                reveal.floatValue = r
                Snapshot.sendApplyNotifications()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                val view = controller.get().window.decorView
                view.draw(Canvas(Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)))
                shadowOf(Looper.getMainLooper()).idle()
                assertEquals("node at $r", IntSize(screenW, screenH), node)
                assertEquals("window at $r", HomeLayers.menuViewport(r, screenH.toFloat()).roundToInt(), window.height)
                val max = scroll!!.maxValue
                assertEquals("scroll range at $r", range ?: max, max)
                range = max
            }
            assertEquals(screenH * 2, range)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun theLayerDimsWhatItDrawsNotAPictureOfItsOwnSize() {
        for (r in reveals) {
            val layer = GraphicsLayerScope().apply { placeMenu(r, screenW.toFloat()) }
            // Through a picture the layer's size, the window past the screen's foot would be cut.
            assertEquals("at $r", CompositingStrategy.ModulateAlpha, layer.compositingStrategy)
            assertEquals(HomeLayers.menuScale(r), layer.scaleX, 0f)
            assertEquals(HomeLayers.menuScale(r), layer.scaleY, 0f)
            assertEquals(TransformOrigin(0f, 0.5f), layer.transformOrigin)
            assertEquals(1f + (HomeLayers.BackAlpha - 1f) * r, layer.alpha, 1e-6f)
        }
    }
}
