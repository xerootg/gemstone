package io.github.xerootg.gemstone.motion

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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

    private class Held(val finger: TestFinger, val state: () -> HoldState) {
        fun pass(millis: Long) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun held(select: Int = GemMotion.HoldSelect, flash: Boolean = false, deepen: Int = 0, test: Held.() -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        var hold: HoldState? = null
        try {
            controller.get().setContent(screen.recomposer) {
                val state = rememberHold(select = select, flash = flash, deepen = deepen)
                hold = state
                Box(Modifier.fillMaxSize().gemHold(state, onLongClick = null, onClick = {}))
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
        pass(GemMotion.frames(8).toLong())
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
        pass(GemMotion.frames(10).toLong())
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
}
