package io.github.xerootg.gemstone.ui

import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import java.time.Duration
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.dp
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.motion.LocalTransition
import io.github.xerootg.gemstone.motion.Phase
import io.github.xerootg.gemstone.motion.TransitionScope
import io.github.xerootg.gemstone.motion.canvasPx
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The header as drawn at the start of its arrival: where a tapped word was, or its default place. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class GiantHeaderFlightTest {
    /** Lays out a header arriving with [hero], its flight not yet begun; returns where its word is drawn and the screen's width. */
    private fun drawnAtStart(hero: HeroOrigin?): Pair<Rect, Float> {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            val width = activity.resources.displayMetrics.widthPixels.toFloat()
            val height = activity.resources.displayMetrics.heightPixels.toFloat()
            activity.setContent {
                val arriving = TransitionScope(Phase.EnterForward, { 0f }, hero = hero, heroProgress = { 0f }, screenWidthPx = width, screenHeightPx = height)
                CompositionLocalProvider(LocalTransition provides arriving) {
                    Box(Modifier.fillMaxSize()) { GiantHeader("music", Modifier.offset(y = 20.dp)) }
                }
            }
            // The header finds its resting place on the first frame and draws from it on the next.
            repeat(3) {
                Snapshot.sendApplyNotifications()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            }
            val root = rootOf(activity.window.decorView)!!.semanticsOwner.unmergedRootSemanticsNode
            return wordIn(root)!!.boundsInRoot to width
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private fun rootOf(view: View): ViewRootForTest? = when (view) {
        is ViewRootForTest -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { rootOf(view.getChildAt(it)) }
        else -> null
    }

    private fun wordIn(node: SemanticsNode): SemanticsNode? =
        if (SemanticsProperties.Text in node.config) node else node.children.firstNotNullOfOrNull(::wordIn)

    @Test
    fun withNoTappedWordItStartsSmallAtTheLeftEdgeLowOnTheScreen() {
        val (drawn, width) = drawnAtStart(hero = null)
        assertEquals(0f, drawn.left, 1f)
        assertEquals(canvasPx(190f, width), drawn.center.y, 2f)
    }

    @Test
    fun withATappedWordItStartsWhereThatWordWas() {
        val tapped = Rect(40f, 300f, 140f, 330f)
        val (drawn, _) = drawnAtStart(HeroOrigin("music", tapped))
        assertEquals(tapped.left, drawn.left, 1f)
        assertEquals(tapped.center.y, drawn.center.y, 2f)
        assertEquals(tapped.height, drawn.height, 2f)
    }
}
