package io.github.xerootg.gemstone.motion

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.snapshots.Snapshot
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * The hold's stages as a finger finds them: dark at the touch, lit at once at the first stage,
 * and settling evenly on release; with a flash, a quick tap lights fully and settles; with a
 * second stage, it builds from the first to full by its time.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class HoldTest {
    @get:Rule
    val screen = TestRecomposer()

    // For a test that races an animation against a long press's timeout, both on the clock.
    @get:Rule
    val clockScreen = TestRecomposer(onClock = true)

    private class Held(val finger: TestFinger, val state: () -> HoldState) {
        fun pass(millis: Long) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idle()
        }

        /**
         * Runs well past an eight-frame fade a frame at a time. The test's frames run off the
         * main thread's queue, and one long idle can run fewer of them than its length holds, so
         * a fade is stepped through rather than waited out in one go.
         */
        fun settle() = repeat(SettleFrames) { pass(16) }
    }

    /** A held row filling the screen, or with [scrolls] a row twice the screen's width in a sideways scroll. */
    private fun held(select: Int = GemMotion.HoldSelect, flash: Boolean = false, deepen: Int = 0, scrolls: Boolean = false, test: Held.() -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        var hold: HoldState? = null
        try {
            controller.get().setContent(screen.recomposer) {
                val state = rememberHold(select = select, flash = flash, deepen = deepen)
                hold = state
                val row = Modifier.gemHold(state, onLongClick = null, onClick = {})
                if (scrolls) {
                    // The screen's width is read outside the scroll, which offers its content no limit.
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val wide = maxWidth * 2
                        Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
                            Box(row.width(wide).fillMaxHeight())
                        }
                    }
                } else {
                    Box(Modifier.fillMaxSize().then(row))
                }
            }
            val held = Held(TestFinger(controller.get().window.decorView)) { hold!! }
            held.pass(100)
            held.test()
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun darkAtTheTouchThenFullyLitAtTheFirstStage() = held {
        finger.down(100f, 100f)
        finger.hold(GemMotion.HoldSelect - 150L)
        assertEquals(0f, state().level, 0f)
        finger.hold(200)
        pass(16)
        assertEquals(1f, state().level, 0f)
    }

    @Test
    fun letGoItSettlesOverEightFrames() = held {
        finger.down(100f, 100f)
        finger.hold(GemMotion.HoldSelect + 100L)
        finger.up()
        pass(GemMotion.frames(4).toLong())
        assertTrue("part way down: ${state().level}", state().level in 0.2f..0.8f)
        settle()
        assertEquals(0f, state().level, 0f)
    }

    @Test
    fun aQuickTapLightsNothingWithoutAFlash() = held {
        finger.tap(100f, 100f)
        pass(16)
        assertEquals(0f, state().level, 0f)
    }

    @Test
    fun aQuickTapFlashesFullyAndSettlesWithAFlash() = held(flash = true) {
        finger.tap(100f, 100f)
        pass(16)
        assertTrue("lit by the tap: ${state().level}", state().level > 0.8f)
        settle()
        assertEquals(0f, state().level, 0f)
    }

    @Test
    fun theSecondStageBuildsFromTheFirstToFullByItsTime() = held(deepen = GemMotion.HoldMenu) {
        finger.down(100f, 100f)
        finger.hold(GemMotion.HoldSelect + 50L)
        pass(16)
        assertEquals(1f, state().level, 0f)
        assertTrue("just started: ${state().depth}", state().depth < 0.3f)
        finger.hold((GemMotion.HoldMenu - GemMotion.HoldSelect).toLong())
        pass(16)
        assertEquals(1f, state().depth, 0f)
    }

    @Test
    fun aTouchThatTurnsIntoAScrollStaysDarkEvenWithAFlash() = held(flash = true, scrolls = true) {
        finger.down(300f, 100f)
        // Well past the touch slop, a frame at a time, as a scroll does.
        finger.moveBy(-200f, frames = 8)
        finger.up()
        pass(16)
        assertEquals(0f, state().level, 0f)
        settle()
        assertEquals(0f, state().level, 0f)
    }

    @Test
    fun aNewTouchDuringTheFadeStartsDark() = held(flash = true) {
        finger.tap(100f, 100f)
        pass(GemMotion.frames(3).toLong())
        assertTrue("fading: ${state().level}", state().level in 0.1f..0.9f)
        finger.down(100f, 100f)
        finger.hold(GemMotion.HoldSelect / 2L)
        assertEquals(0f, state().level, 0f)
    }

    @Test
    fun aNewTouchDuringTheFadeInAScrollerIsDarkBeforeThePressIsTold() = held(flash = true, scrolls = true) {
        finger.tap(300f, 100f)
        pass(GemMotion.frames(3).toLong())
        assertTrue("fading: ${state().level}", state().level in 0.1f..0.95f)
        // One frame on: the scroller is still holding the press back.
        finger.down(300f, 100f)
        pass(16)
        assertEquals("dark at the touch", 0f, state().level, 0f)
        finger.up()
    }

    @Test
    fun theSecondStageIsFullWhenTheMenuOpensInsideAScroller() {
        // As the quick list's now-playing tile: in a scroller, which holds a press back a moment
        // in case it turns into a scroll, with the long press waiting for the second stage.
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        var hold: HoldState? = null
        var depthAtMenu: Float? = null
        var levelAtMenu: Float? = null
        try {
            controller.get().setContent(clockScreen.recomposer) {
                val state = rememberHold(deepen = GemMotion.HoldMenu)
                hold = state
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    HoldTiming {
                        Box(
                            Modifier.fillMaxWidth().height(300.dp).gemHold(
                                state,
                                onLongClick = {
                                    depthAtMenu = state.depth
                                    levelAtMenu = state.level
                                },
                                onClick = {},
                            ),
                        )
                    }
                    Spacer(Modifier.height(3000.dp))
                }
            }
            val held = Held(TestFinger(controller.get().window.decorView)) { hold!! }
            held.pass(100)
            held.finger.down(100f, 100f)
            held.finger.hold(GemMotion.HoldMenu + 200L)
            assertEquals("lit when the menu opens", 1f, levelAtMenu!!, 0f)
            assertEquals("the second stage is full when the menu opens", 1f, depthAtMenu!!, 0f)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private companion object {
        /** Comfortably more frames than the longest fade here. */
        const val SettleFrames = 16
    }
}
