package io.github.xerootg.gemstone.home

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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.xerootg.gemstone.TestRecomposer
import io.github.xerootg.gemstone.motion.LocalScreenMotion
import io.github.xerootg.gemstone.motion.LocalTransition
import io.github.xerootg.gemstone.motion.Phase
import io.github.xerootg.gemstone.motion.ScreenMotion
import io.github.xerootg.gemstone.motion.TransitionScope
import io.github.xerootg.gemstone.motion.canvasPx
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * Touches on home's two layers land on what is drawn under them, at rest, part way through the
 * switch, and while home waits hidden on a return: the strip and the menu's button at the back
 * keep working while the menu waits hidden, and the play button at the back brings the menu
 * forward wherever the switch has carried it, never opening a quick list row it passes over.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
class HomeSwitchTest {
    @get:Rule
    val screen = TestRecomposer()

    private class Taps {
        var rows = 0
        var words = 0
        var play = 0
    }

    // Where the switch is on the screen, in window pixels.
    private var origin = Offset.Zero
    private var size = IntSize.Zero

    // The play button's cell in the menu's layer, before the layer's scale: its top in pixels,
    // and its size in dp, near the real button's.
    private val playTop = 300
    private companion object {
        const val CellWidth = 70
        const val CellHeight = 80
    }

    private fun returning() = TransitionScope(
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
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun tap(view: android.view.View, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val wx = origin.x + x
        val wy = origin.y + y
        view.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, wx, wy, 0))
        view.dispatchTouchEvent(MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, wx, wy, 0))
        settle()
    }

    private fun home(state: HomeState, transition: TransitionScope, taps: Taps, check: (android.view.View) -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            controller.get().setContent(screen.recomposer) {
                CompositionLocalProvider(LocalTransition provides transition, LocalScreenMotion provides ScreenMotion.Home) {
                    Box(
                        Modifier.fillMaxSize().onGloballyPositioned {
                            origin = it.positionInWindow()
                            size = it.size
                        },
                    ) {
                        HomeSwitch(
                            state = state,
                            quickList = { place -> Box(place) { Box(Modifier.fillMaxSize().clickable { taps.rows++ }) } },
                            menu = { layer, _ ->
                                Column(layer.fillMaxSize()) {
                                    repeat(14) { Box(Modifier.fillMaxWidth().height(64.dp).clickable { taps.words++ }) }
                                }
                            },
                            playButton = { inFront ->
                                Box(
                                    Modifier
                                        .offset { IntOffset(0, playTop) }
                                        .size(CellWidth.dp, CellHeight.dp)
                                        .then(if (inFront) Modifier.clickable { taps.play++ } else Modifier),
                                )
                            },
                        )
                    }
                }
            }
            settle()
            density = controller.get().resources.displayMetrics.density
            val view = controller.get().window.decorView
            view.draw(Canvas(Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)))
            check(view)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private fun w() = size.width.toFloat()
    private fun h() = size.height.toFloat()
    private var density = 1f
    private fun cellWidth() = CellWidth * density
    private fun cellHeight() = CellHeight * density
    private fun stripWidth() = w() * 52f / 272f

    // Where a point of the menu's layer is drawn on the screen for [reveal].
    private fun inMenuLayer(reveal: Float, x: Float, y: Float): Offset {
        val s = HomeLayers.menuScale(reveal)
        return Offset(canvasPx(HomeLayers.menuShift(reveal), w()) + x * s, h() / 2f + (y - h() / 2f) * s)
    }

    private fun onQuickList(reveal: Float, at: Offset): Boolean {
        val left = canvasPx(HomeLayers.quickLeft(reveal), w())
        val right = left + canvasPx(HomeLayers.QuickWidth, w()) * HomeLayers.quickScale(reveal)
        return at.x in left..right && at.y in HomeLayers.quickTop(reveal, h())..h()
    }

    @Test
    fun theStripStillOpensTheQuickListWhileHomeWaitsHidden() {
        val state = HomeState()
        val taps = Taps()
        home(state, returning(), taps) { view ->
            tap(view, stripWidth() / 2f, h() * 0.8f)
            assertEquals("the strip brings the quick list forward", 1f, state.reveal.targetValue)
        }
    }

    @Test
    fun theHiddenPlayButtonTakesNothingWhileHomeWaitsHidden() {
        val state = HomeState()
        val taps = Taps()
        home(state, returning(), taps) { view ->
            tap(view, cellWidth() / 2f, playTop + cellHeight() / 2f)
            assertEquals("the hidden play button does nothing", 0, taps.play)
            assertEquals("nor does the strip under it", 0f, state.reveal.targetValue)
        }
    }

    @Test
    fun theMenuAtTheBackStillClosesTheQuickListWhileHomeWaitsHidden() {
        val state = HomeState()
        runBlocking { state.reveal.snapTo(1f) }
        val taps = Taps()
        home(state, returning(), taps) { view ->
            // Over the middle of the menu, where its play button's layer lies.
            tap(view, w() * 0.9f, h() / 2f)
            assertEquals("a tap on the menu brings it forward", 0f, state.reveal.targetValue)
        }
    }

    @Test
    fun theMenuAtTheBackTakesATouchFromTheTopOfTheScreenToTheFoot() {
        for (y in listOf(0.03f, 0.97f)) {
            val state = HomeState()
            runBlocking { state.reveal.snapTo(1f) }
            val taps = Taps()
            home(state, TransitionScope(Phase.Idle, { 1f }), taps) { view ->
                tap(view, w() * 0.9f, h() * y)
                assertEquals("a tap at $y of the way down brings the menu forward", 0f, state.reveal.targetValue)
                assertEquals("no menu word opens", 0, taps.words)
            }
        }
    }

    @Test
    fun thePlayButtonAtTheBackBringsTheMenuForwardPartWay() {
        val reveal = 0.6f
        val state = HomeState()
        runBlocking { state.reveal.snapTo(reveal) }
        val taps = Taps()
        home(state, TransitionScope(Phase.Idle, { 1f }), taps) { view ->
            val at = inMenuLayer(reveal, cellWidth() / 2f, playTop + cellHeight() / 2f)
            assertTrue("the play button passes over the quick list here", onQuickList(reveal, at))
            tap(view, at.x, at.y)
            assertEquals("the menu comes forward", 0f, state.reveal.targetValue)
            assertEquals("no quick list row opens", 0, taps.rows)
            assertEquals("the button does not play", 0, taps.play)
        }
    }
}
