package io.github.xerootg.gemstone.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.unit.dp
import io.github.xerootg.gemstone.TestRecomposer
import io.github.xerootg.gemstone.motion.HoldState
import org.junit.After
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

/** The one held-picture look: how lit it is through the hold, and what it draws on each page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HeldPictureTest {
    @get:Rule
    val screen = TestRecomposer()

    @Test
    fun darkUntilTheFirstStageThenFromItsStartToFullByTheSecond() {
        assertEquals(0f, heldPictureLevel(0f, 0f, 0.7f), 0f)
        // Nothing lights before the first stage, however far the second has run.
        assertEquals(0f, heldPictureLevel(0f, 1f, 0.7f), 0f)
        assertEquals(0.7f, heldPictureLevel(1f, 0f, 0.7f), 1e-6f)
        assertEquals(0.85f, heldPictureLevel(1f, 0.5f, 0.7f), 1e-6f)
        assertEquals(1f, heldPictureLevel(1f, 1f, 0.7f), 1e-6f)
        // Starting full, the second stage changes nothing.
        assertEquals(1f, heldPictureLevel(1f, 0f, 1f), 0f)
        // A release fades it evenly from wherever it stood.
        assertEquals(0.5f, heldPictureLevel(0.5f, 1f, 0.7f), 1e-6f)
    }

    @Test
    fun onADarkPageTheHighlightReachesPastThePicture() {
        val shot = held(dark = true)
        // Inside the reach, outside the picture: the highlight lights the black page.
        assertTrue("lit: ${shot.at(PictureAt - Reach / 2, PictureAt + Side / 2)}", shot.at(PictureAt - Reach / 2, PictureAt + Side / 2) > 20)
        // Past the reach the page is untouched.
        assertEquals(0, shot.at(PictureAt - Reach - 4, PictureAt + Side / 2))
    }

    @Test
    fun onALightPageOnlyTheFrameShows() {
        val shot = held(dark = false)
        // White page: inside the reach there is no grey wash, only the frame on its outer edge.
        assertEquals(255, shot.at(PictureAt - Reach / 2, PictureAt + Side / 2))
        assertTrue("frame: ${shot.at(PictureAt - Reach, PictureAt + Side / 2)}", shot.at(PictureAt - Reach, PictureAt + Side / 2) < 200)
    }

    private class Shot(val bitmap: Bitmap, val density: Float) {
        /** The red channel at [x], [y] dp, which on these grey pages is its brightness. */
        fun at(x: Float, y: Float): Int = android.graphics.Color.red(bitmap.getPixel((x * density).toInt(), (y * density).toInt()))
    }

    private var controller: ActivityController<ComponentActivity>? = null

    /** A [Side]-dp picture with a [Reach]-dp held look, held, on a page of the given theme. */
    private fun held(dark: Boolean): Shot {
        val hold = HoldState()
        compose(dark) {
            Box(Modifier.offset(PictureAt.dp, PictureAt.dp).size(Side.dp).heldPicture(hold, reach = Reach.dp))
        }
        screen.launch { hold.glow.snapTo(1f) }
        frame()
        val view = root().view
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        return Shot(bitmap, view.resources.displayMetrics.density)
    }

    private fun compose(dark: Boolean, content: @Composable () -> Unit) {
        val built = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = built
        built.get().setContent(screen.recomposer) {
            CompositionLocalProvider(LocalPalette provides gemPalette(dark, GemAccents[0].second)) {
                Box(Modifier.fillMaxSize().background(LocalPalette.current.background)) { content() }
            }
        }
        frame()
    }

    private fun root(): ViewRootForTest {
        fun find(view: View): ViewRootForTest? = view as? ViewRootForTest ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        return find(controller!!.get().window.decorView)!!
    }

    private fun frame() {
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(17))
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun close() {
        controller?.pause()?.stop()?.destroy()
    }

    private companion object {
        const val PictureAt = 40f
        const val Side = 64f
        const val Reach = 12f
    }
}
