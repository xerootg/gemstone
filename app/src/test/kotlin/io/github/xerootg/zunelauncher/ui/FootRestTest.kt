package io.github.xerootg.zunelauncher.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.math.roundToInt

/** Where [footTop] stands content, and that [restOnFoot] lays out under any room it is given. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FootRestTest {
    @Test
    fun shortContentRestsOnTheFoot() {
        assertEquals(400, footTop(600, 200))
        assertEquals(0, footTop(200, 200))
    }

    @Test
    fun tallContentStartsAtTheTopNeverAbove() {
        assertEquals(0, footTop(200, 500))
        assertEquals(0, footTop(0, 10))
    }

    @Test
    fun noFootMeansTheTop() {
        assertEquals(0, footTop(Constraints.Infinity, 300))
    }

    private class Seen {
        var size = IntSize.Zero
        var top = Float.NaN
    }

    /**
     * Lays a room [room] pixels tall (or with no height limit, when null) holding a column of
     * [content] pixels under [restOnFoot], scrolling as the marketplace's front page does unless
     * [scroll] is false, and reports the column's size and where its content's top landed. A
     * scrolling column cannot itself be measured without a height limit, whatever holds it, so
     * that case is laid out plain.
     */
    private fun layOut(room: Int?, content: Int, scroll: Boolean = true): Pair<Seen, Seen> {
        val column = Seen()
        val stack = Seen()
        var roomTop = 0f
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            controller.get().setContent {
                val density = LocalDensity.current
                val host = if (room == null) {
                    Modifier.fillMaxSize().wrapContentHeight(Alignment.Top, unbounded = true)
                } else {
                    with(density) { Modifier.requiredSize(1000.toDp(), room.toDp()) }
                }
                // The room may be larger than the window, which centres it: places are read from its top.
                Box(host.onGloballyPositioned { roomTop = it.positionInRoot().y }) {
                    Column(
                        // The size taken between the two is the scrolling view's, not its content's.
                        Modifier.fillMaxWidth().restOnFoot()
                            .onGloballyPositioned { column.size = it.size }
                            .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                    ) {
                        Spacer(
                            Modifier.fillMaxWidth().height(with(density) { content.toDp() })
                                .onGloballyPositioned { stack.top = it.positionInRoot().y - roomTop },
                        )
                    }
                }
            }
            shadowOf(Looper.getMainLooper()).idle()
            val view = controller.get().window.decorView
            view.draw(Canvas(Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)))
            shadowOf(Looper.getMainLooper()).idle()
        } finally {
            controller.pause().stop().destroy()
        }
        return column to stack
    }

    @Test
    fun aShortStackStandsOnTheRoomsFoot() {
        val (column, stack) = layOut(room = 1200, content = 300)
        assertEquals(300, column.size.height)
        assertEquals(900, stack.top.roundToInt())
    }

    @Test
    fun aStackTallerThanTheRoomStartsAtItsTopAndScrolls() {
        val (column, stack) = layOut(room = 400, content = 1000)
        assertEquals(400, column.size.height)
        assertEquals(0, stack.top.roundToInt())
    }

    @Test
    fun withNoHeightLimitTheStackStandsAtTheTop() {
        val (column, stack) = layOut(room = null, content = 300, scroll = false)
        assertEquals(300, column.size.height)
        assertEquals(0, stack.top.roundToInt())
    }
}
