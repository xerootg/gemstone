package io.github.xerootg.gemstone.ui

import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import io.github.xerootg.gemstone.TestFinger
import io.github.xerootg.gemstone.TestRecomposer
import io.github.xerootg.gemstone.motion.GemMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
 * The shared press glow and the press-and-hold area built on it: full at the touch, out at an
 * even pace over its settle frames once let go; a tap acts, and a hold opens the menu at the
 * second hold stage rather than the system's long press.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PressGlowTest {
    @get:Rule
    val screen = TestRecomposer()

    private inner class Area(val controller: ActivityController<ComponentActivity>) {
        lateinit var glow: PressGlow
        var taps = 0
        var holds = 0
        val finger = TestFinger(controller.get().window.decorView)
        val width get() = controller.get().window.decorView.width.toFloat()

        fun press() = finger.down(width / 2f, width / 2f)

        fun pass(millis: Long) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idle()
        }

        /** The area's node as a screen reader finds it. */
        fun node(): SemanticsNode {
            fun root(view: View): ViewRootForTest? = view as? ViewRootForTest
                ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { root(group.getChildAt(it)) } }
            fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
            return walk(root(controller.get().window.decorView)!!.semanticsOwner.unmergedRootSemanticsNode)
                .single { SemanticsActions.OnLongClick in it.config }
        }
    }

    private fun area(settle: Int = 8, tappable: Boolean = true, test: Area.() -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val area = Area(controller)
        try {
            controller.get().setContent(screen.recomposer) {
                area.glow = rememberPressGlow(settle)
                PressHold(
                    area.glow,
                    onTap = if (tappable) ({ area.taps++ }) else null,
                    onHold = { area.holds++ },
                    tapLabel = "open it",
                    holdLabel = "menu",
                    modifier = Modifier.fillMaxSize(),
                ) { Box(Modifier.fillMaxSize()) }
            }
            area.pass(100)
            area.test()
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun theGlowGoesOutEvenlyOverItsSettleFrames() {
        val fade = pressGlowFade(8)
        assertEquals(GemMotion.frames(8), fade.durationMillis)
        assertEquals(LinearEasing, fade.easing)
        assertEquals(GemMotion.frames(7), pressGlowFade(7).durationMillis)
    }

    @Test
    fun aPressLightsAtOnceAndGoesOutOverTheSettle() = area(settle = 8) {
        assertEquals(0f, glow.level, 0f)
        press()
        pass(16)
        assertEquals("full at the touch", 1f, glow.level, 0f)
        finger.up()
        val drawn = List(12) { pass(16); glow.level }
        drawn.zipWithNext().forEach { (was, now) -> assertTrue("never brighter: $drawn", now <= was) }
        val steps = drawn.zipWithNext().map { (was, now) -> was - now }.filter { it > 0.01f }
        // Each whole frame takes off the same share; the last frame may hold only the remainder.
        steps.dropLast(1).forEach { assertEquals("an even step: $drawn", 16f / GemMotion.frames(8), it, 0.02f) }
        assertEquals(0f, drawn.last(), 0f)
        assertEquals(1, taps)
        assertEquals(0, holds)
    }

    @Test
    fun aHoldOpensTheMenuAtTheSecondStageAndNotBefore() = area {
        press()
        finger.hold(GemMotion.HoldMenu - 100L)
        assertEquals("not yet at the system's own long press", 0, holds)
        finger.hold(150)
        assertEquals(1, holds)
        finger.up()
        assertEquals("a hold is not also a tap", 0, taps)
    }

    @Test
    fun withNoTapOnlyTheHoldActsAndNoTapIsOffered() = area(tappable = false) {
        val heard = node().config
        assertTrue("no tap is offered", SemanticsActions.OnClick !in heard)
        assertEquals("menu", heard[SemanticsActions.OnLongClick].label)
        press()
        pass(16)
        assertEquals("still lights, so the hold reads as a press", 1f, glow.level, 0f)
        finger.up()
        assertEquals(0, holds)
        press()
        finger.hold(GemMotion.HoldMenu + 50L)
        assertEquals(1, holds)
        finger.up()
        repeat(12) { pass(16) }
        assertEquals("let go, it goes out", 0f, glow.level, 0f)
        assertEquals("a tap still does nothing", 0, taps)
        heard[SemanticsActions.OnLongClick].action!!()
        assertEquals("a screen reader's hold opens the menu", 2, holds)
    }
}
