package io.github.xerootg.gemstone.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import io.github.xerootg.gemstone.TestFinger
import io.github.xerootg.gemstone.TestRecomposer
import io.github.xerootg.gemstone.motion.GemMotion
import io.github.xerootg.gemstone.motion.LocalBack
import io.github.xerootg.gemstone.motion.LocalTransition
import io.github.xerootg.gemstone.motion.Phase
import io.github.xerootg.gemstone.motion.TransitionScope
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
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/**
 * The page header as a finger finds it: holding the back strip lights the giant word to full
 * before the page moves, letting go sends the page back while the word dims on its way out, and
 * a quick tap goes back without lighting it. The word's opacity is read from what is drawn.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PageHeaderPressTest {
    @get:Rule
    val screen = TestRecomposer()

    private val idle = TransitionScope(Phase.Idle, { 1f })

    /** The page as the test holds it: its transition, which going back moves on, and how often it went back. */
    private inner class Page(val controller: ActivityController<ComponentActivity>) {
        val transition = mutableStateOf(idle)
        var backs = 0
        val finger = TestFinger(controller.get().window.decorView)
        val width get() = controller.get().window.decorView.width.toFloat()

        /** The middle of the back strip, which runs across the top 65 units. */
        fun pressBack() = finger.down(width / 2f, width * 30f / 272f)

        /** Runs [millis] of the screen's frames. */
        fun pass(millis: Long) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idle()
        }

        /**
         * The giant word's opacity as drawn, 0..1: the most opaque pixel of the page, drawn on
         * nothing, since the word is all the header draws and its strokes are wide enough to
         * cover whole pixels.
         */
        fun drawnOpacity(): Float {
            val view = composeView(controller.get().window.decorView)!!
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            return pixels.maxOf { it ushr 24 } / 255f
        }
    }

    private fun composeView(view: View): View? = when (view) {
        is ViewRootForTest -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { composeView(view.getChildAt(it)) }
        else -> null
    }

    private fun page(test: Page.() -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val page = Page(controller)
        try {
            controller.get().setContent(screen.recomposer) {
                // Going back starts the page's exit: the header returns with no tapped word, its
                // flight held at its start so only the press changes what is drawn.
                val back = {
                    page.backs++
                    page.transition.value = TransitionScope(
                        Phase.ExitBack, { 0f }, heroProgress = { 0f },
                        screenWidthPx = page.width, screenHeightPx = page.width * 2f,
                    )
                }
                CompositionLocalProvider(LocalTransition provides page.transition.value, LocalBack provides back) {
                    Box(Modifier.fillMaxSize()) { PageHeader("music") }
                }
            }
            // The header finds its resting place on the first frame and draws from it on the next.
            page.pass(100)
            page.test()
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun atRestTheWordIsDimmed() = page {
        assertEquals(0.4f, drawnOpacity(), Slack)
    }

    @Test
    fun holdingTheBackStripLightsTheWordToFullBeforeThePageMoves() = page {
        pressBack()
        finger.hold(GemMotion.HeaderHold.toLong() + 50)
        pass(16)
        assertEquals(1f, drawnOpacity(), Slack)
        assertEquals("nothing goes back while the strip is held", 0, backs)
    }

    @Test
    fun lettingGoGoesBackAndTheWordKeepsDimmingAsThePageLeaves() = page {
        pressBack()
        finger.hold(GemMotion.HeaderHold.toLong() + 50)
        finger.up()
        assertEquals(1, backs)
        assertEquals(Phase.ExitBack, transition.value.phase)
        assertTrue("still lit as the page starts to leave", drawnOpacity() > 0.9f)
        // The settle runs on through the exit, frame by frame from full down to the word's own
        // opacity, evenly over its frames.
        val drawn = List(GemMotion.HeaderSettle + 10) { pass(16); drawnOpacity() }
        drawn.zipWithNext().forEach { (was, now) -> assertTrue("never brighter: $was then $now", now <= was + Slack / 2) }
        val dimming = drawn.zipWithNext().map { (was, now) -> was - now }.filter { it > Slack / 2 }
        assertEquals("dims over the settle's frames: $drawn", GemMotion.HeaderSettle.toFloat(), dimming.size.toFloat(), 1f)
        dimming.forEach { assertEquals("an even step: $drawn", 0.6f / GemMotion.HeaderSettle, it, 0.01f) }
        assertEquals(0.4f, drawn.last(), Slack)
        assertEquals(Phase.ExitBack, transition.value.phase)
    }

    @Test
    fun aQuickTapGoesBackWithoutLightingTheWord() = page {
        pressBack()
        pass(16)
        assertEquals(0.4f, drawnOpacity(), Slack)
        finger.up()
        assertEquals(1, backs)
        // Never lit at any frame after the tap either.
        repeat(30) {
            pass(16)
            assertEquals(0.4f, drawnOpacity(), Slack)
        }
    }

    private companion object {
        /** Antialiasing and the pixel's eight bits, at most. */
        const val Slack = 0.02f
    }
}
