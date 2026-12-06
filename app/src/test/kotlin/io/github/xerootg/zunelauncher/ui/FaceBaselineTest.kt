package io.github.xerootg.zunelauncher.ui

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** That a hung line's baseline lands the ascent of the face in use below its box's top. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FaceBaselineTest {
    private class Seen(var baseline: Float = Float.NaN, var expected: Float = Float.NaN)

    /** Hangs a line of [ZuneType.Item] 10 units down in a face of [ascent] ems, and reports where its baseline landed and where it should. */
    private fun hang(ascent: Float): Seen {
        val seen = Seen()
        val face = ZuneFace(Selawik, FaceSlot.entries.associateWith { ascent })
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            controller.get().setContent {
                CompositionLocalProvider(LocalZuneFace provides face) {
                    val density = LocalDensity.current
                    seen.expected = with(density) { zuneUnits(10f).toPx() + ascent * ZuneType.Item.fontSize.toPx() }
                    Box {
                        ZuneText(
                            "hung",
                            ZuneType.Item,
                            Modifier.hangFrom(10f, ZuneType.Item).onGloballyPositioned { seen.baseline = it.positionInRoot().y + it[FirstBaseline] },
                        )
                    }
                }
            }
            shadowOf(Looper.getMainLooper()).idle()
        } finally {
            controller.pause().stop().destroy()
        }
        return seen
    }

    @Test
    fun theBaselineFollowsTheAscentOfTheFaceInUse() {
        val bundled = hang(ZuneFace.BuiltInAscent)
        val taller = hang(1.3f)
        assertEquals(bundled.expected, bundled.baseline, 1f)
        assertEquals(taller.expected, taller.baseline, 1f)
        assertTrue(taller.baseline - bundled.baseline > 5f)
    }

    @Test
    fun aComputedBaselineTakesTheAscentGiven() {
        assertEquals(10f + 1.3f * TypeRule.emUnits(32f), TypeRule.baselineBelow(10f, 32f, 1.3f), 1e-4f)
    }
}
