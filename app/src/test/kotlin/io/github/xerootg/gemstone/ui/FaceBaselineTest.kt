package io.github.xerootg.gemstone.ui

import android.app.Application
import android.graphics.Typeface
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
import io.github.xerootg.gemstone.data.OwnFonts
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** That a hung line's baseline lands the ascent of the face in use below its box's top. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FaceBaselineTest {
    @get:Rule
    val folder = TemporaryFolder()

    private class Seen(var baseline: Float = Float.NaN, var expected: Float = Float.NaN)

    /** Hangs a line of [GemType.Item] 10 units down in a face of [ascent] ems, and reports where its baseline landed and where it should. */
    private fun hang(ascent: Float): Seen = hang(GemFace(Selawik, FaceSlot.entries.associateWith { ascent }), ascent)

    /** Hangs a line of [GemType.Item] 10 units down in [face], and reports where its baseline landed and where an [ascent] puts it. */
    private fun hang(face: GemFace, ascent: Float): Seen {
        val seen = Seen()
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            controller.get().setContent {
                CompositionLocalProvider(LocalGemFace provides face) {
                    val density = LocalDensity.current
                    seen.expected = with(density) { gemUnits(10f).toPx() + ascent * GemType.Item.fontSize.toPx() }
                    Box {
                        GemText(
                            "hung",
                            GemType.Item,
                            Modifier.hangFrom(10f, GemType.Item).onGloballyPositioned { seen.baseline = it.positionInRoot().y + it[FirstBaseline] },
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
        val bundled = hang(GemFace.BuiltInAscent)
        val taller = hang(1.3f)
        assertEquals(bundled.expected, bundled.baseline, 1f)
        assertEquals(taller.expected, taller.baseline, 1f)
        assertTrue(taller.baseline - bundled.baseline > 5f)
    }

    @Test
    fun anOwnFontFileHangsByTheAscentItStates() {
        // A file stating a 1.3 em ascent, kept and drawn as the owner's font.
        val fonts = OwnFonts(folder.newFolder("fonts")) { Typeface.DEFAULT }
        runBlocking { fonts.add(FaceSlot.Regular) { TestFonts.font("Plain Sans", "Regular", windowsAscent = 1300).inputStream() } }
        val own = hang(fonts.faceFor(chosen = true), 1.3f)
        val bundled = hang(GemFace.BuiltInAscent)
        assertEquals(own.expected, own.baseline, 1f)
        assertTrue(own.baseline - bundled.baseline > 5f)
    }

    @Test
    fun aComputedBaselineTakesTheAscentGiven() {
        assertEquals(10f + 1.3f * TypeRule.emUnits(32f), TypeRule.baselineBelow(10f, 32f, 1.3f), 1e-4f)
    }
}
