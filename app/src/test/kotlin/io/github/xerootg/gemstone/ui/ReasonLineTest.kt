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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.TextLayoutResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The reason over a fixed layout's buttons: it hangs from the left, grows upward to two lines and is never shrunk. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReasonLineTest {
    private var controller: ActivityController<ComponentActivity>? = null

    @Test
    fun aLongerReasonWrapsUpwardAtTheSameSizeFromTheSameLeftEdge() {
        val short = "its source keeps no ratings"
        val long = "books and podcasts play in order; queue songs to shuffle or repeat, or anything else that is long"
        compose {
            Box(Modifier.offset(gemUnits(16f), gemUnits(300f)).width(gemUnits(200f))) { ReasonLine(short, baseline = 13f) }
            Box(Modifier.offset(gemUnits(16f), gemUnits(300f)).width(gemUnits(200f))) { ReasonLine(long, baseline = 13f) }
        }
        val one = line(short)
        val more = line(long)
        assertEquals(1, one.layout.lineCount)
        assertTrue("the long reason wraps rather than being cut", more.layout.lineCount > 1)
        // Never shrunk to fit: the same size whatever the length.
        assertEquals(one.layout.layoutInput.style.fontSize, more.layout.layoutInput.style.fontSize)
        // Both hang from the same left edge, and their last lines stand on the same baseline, so
        // the longer one grows upward, away from what stands below.
        assertEquals(one.bounds.left, more.bounds.left, 0.5f)
        val lastOne = one.bounds.top + one.layout.getLineBaseline(0)
        val lastMore = more.bounds.top + more.layout.getLineBaseline(more.layout.lineCount - 1)
        assertEquals(lastOne, lastMore, 0.5f)
        assertTrue(more.bounds.top < one.bounds.top)
    }

    @Test
    fun aReasonPastTwoLinesIsCutAtTheEndNotLetRunUpward() {
        val name = "a name that goes on and on, well past anything two lines could ever hold, and further still"
        val words = "cannot be played right now: $name"
        compose {
            Box(Modifier.offset(gemUnits(16f), gemUnits(300f)).width(gemUnits(200f))) { ReasonLine(words, baseline = 13f) }
        }
        val laid = line(words)
        assertEquals(ReasonLines, laid.layout.lineCount)
        assertTrue("its end gives way to an ellipsis", laid.layout.isLineEllipsized(ReasonLines - 1))
        // The fixed words come first, so they are all on the first line, whole.
        assertTrue(laid.layout.getLineEnd(0) >= "cannot be played right now:".length)
    }

    @Test
    fun aFadeOnTheWordsDrawsThemRatherThanClippingThemToTheRoomTheyDoNotTake() {
        compose {
            Box(Modifier.offset(gemUnits(16f), gemUnits(300f)).width(gemUnits(200f))) {
                ReasonLine("its source keeps no ratings", baseline = 13f, inner = Modifier.graphicsLayer { alpha = 0.5f })
            }
        }
        val view = controller!!.get().window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        (root() as View).draw(Canvas(bitmap))
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        assertTrue("the faded words are drawn", pixels.any { (it ushr 24) > 0x10 })
    }

    private class Laid(val bounds: Rect, val layout: TextLayoutResult)

    /** The text [words] as laid out, and where it stands on the screen. */
    private fun line(words: String): Laid {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        val node = walk(root().semanticsOwner.unmergedRootSemanticsNode).single { n ->
            n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.any { it.text == words }
        }
        val results = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
        return Laid(node.boundsInRoot, results.single())
    }

    private fun compose(content: @Composable () -> Unit) {
        val built = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = built
        built.get().setContent(content = content)
        frame()
    }

    private fun root(): ViewRootForTest {
        fun find(view: View): ViewRootForTest? = view as? ViewRootForTest ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        return find(controller!!.get().window.decorView)!!
    }

    private fun frame() {
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idle()
        val view = controller!!.get().window.decorView
        view.draw(Canvas(Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun close() {
        controller?.pause()?.stop()?.destroy()
    }
}
