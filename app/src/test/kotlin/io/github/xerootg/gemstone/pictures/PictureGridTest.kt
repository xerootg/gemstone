package io.github.xerootg.gemstone.pictures

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import io.github.xerootg.gemstone.TestRecomposer
import io.github.xerootg.gemstone.ui.ListTop
import io.github.xerootg.gemstone.ui.LocalContentStart
import io.github.xerootg.gemstone.ui.Status
import io.github.xerootg.gemstone.ui.gemUnits
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The picture grid's line slot: its tiles start at the same place with a line above them or without. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PictureGridTest {
    @get:Rule
    val screen = TestRecomposer()

    @Test
    fun theTilesStartAtTheGridTopWithOrWithoutALine() {
        val line = mutableStateOf(false)
        var top = -1f
        var unit = 0f
        compose {
            unit = with(LocalDensity.current) { gemUnits(1f).toPx() }
            // The block starts on the list line, so the list's own place counts from the window's top.
            CompositionLocalProvider(LocalContentStart provides ListTop) {
                PictureGrid(2, line = if (line.value) { { Status("nothing in here") } } else null) { index ->
                    Box(
                        Modifier.width(gemUnits(136f)).height(gemUnits(136f)).onGloballyPositioned {
                            if (index == 0) top = it.positionInRoot().y
                        },
                    )
                }
            }
        }
        assertEquals(GridTop * unit, top, 1f)
        line.value = true
        frame()
        assertEquals(GridTop * unit, top, 1f)
    }

    private var controller: ActivityController<ComponentActivity>? = null

    private fun compose(content: @Composable () -> Unit) {
        val built = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = built
        built.get().setContent(screen.recomposer, content)
        frame()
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
