package io.github.xerootg.gemstone.home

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
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.unit.dp
import io.github.xerootg.gemstone.TestRecomposer
import io.github.xerootg.gemstone.motion.HoldState
import io.github.xerootg.gemstone.ui.GemAccents
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.gemPalette
import io.github.xerootg.gemstone.ui.heldPicture
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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

/**
 * A fold clips its rows only while it moves: once opened and at rest, a held cover's frame and
 * highlight draw past the fold's bounds, over the blank around it, as on the quick list's
 * now-playing tile.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FoldingTest {
    @get:Rule
    val screen = TestRecomposer()

    @Test
    fun anOpenedFoldLetsAHeldCoverDrawPastItsBounds() {
        val shot = held()
        val middle = PictureAt + Side / 2
        // Above the fold's top and beside its sides, in the reach: lit, not clipped away.
        assertTrue("above: ${shot.at(middle, Above - Reach / 2)}", shot.at(middle, Above - Reach / 2) > 20)
        assertTrue("below: ${shot.at(middle, Above + Side + Reach / 2)}", shot.at(middle, Above + Side + Reach / 2) > 20)
        assertTrue("beside: ${shot.at(PictureAt - Reach / 2, Above + Side / 2)}", shot.at(PictureAt - Reach / 2, Above + Side / 2) > 20)
        // Past the reach, the page is untouched.
        assertEquals(0, shot.at(middle, Above - Reach - 4))
    }

    private class Shot(val bitmap: Bitmap, val density: Float) {
        /** The red channel at [x], [y] dp, which on these grey pages is its brightness. */
        fun at(x: Float, y: Float): Int = android.graphics.Color.red(bitmap.getPixel((x * density).toInt(), (y * density).toInt()))
    }

    private var controller: ActivityController<ComponentActivity>? = null

    /**
     * A held [Side]-dp cover with a [Reach]-dp held look, alone in a fold under a blank band, the
     * fold opened from folded, as a tap on its heading does, and left to come to rest.
     */
    private fun held(): Shot {
        val hold = HoldState()
        var open by mutableStateOf(false)
        compose(dark = true) {
            Column {
                Spacer(Modifier.height(Above.dp))
                Folding(open) {
                    Box(Modifier.padding(start = PictureAt.dp).size(Side.dp).heldPicture(hold, reach = Reach.dp))
                }
                Spacer(Modifier.height(Above.dp))
            }
        }
        open = true
        repeat(60) { frame() }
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
        const val Above = 40f
    }
}
