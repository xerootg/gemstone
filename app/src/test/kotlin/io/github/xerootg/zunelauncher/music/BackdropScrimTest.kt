package io.github.xerootg.zunelauncher.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class BackdropScrimTest {
    private fun grey(level: Int) = (0xFF shl 24) or (level shl 16) or (level shl 8) or level

    @Test
    fun aDarkPictureKeepsTheRestingScrim() {
        val tones = Tones.of(IntArray(100) { grey(60) })
        assertEquals(BackdropScrim.DARK_MIDDLE, BackdropScrim.middleFor(tones, dark = true), 0.001f)
    }

    @Test
    fun aWhitePictureGetsTheDeepestScrim() {
        val tones = Tones.of(IntArray(100) { grey(255) })
        assertEquals(BackdropScrim.DARK_CORNERS, BackdropScrim.middleFor(tones, dark = true), 0.001f)
        // On a light page it is the dark parts that count, and white has none.
        assertEquals(BackdropScrim.LIGHT_MIDDLE, BackdropScrim.middleFor(tones, dark = false), 0.001f)
    }

    @Test
    fun aBrightSkyOverADarkSceneCounts() {
        // A fifth of the picture white, the rest black: the mean is dark, the brightest tenth is not.
        val tones = Tones.of(IntArray(100) { if (it < 20) grey(255) else grey(0) })
        assertEquals(1f, tones.brightest, 0.001f)
        assertEquals(0f, tones.darkest, 0.001f)
        assertEquals(BackdropScrim.DARK_CORNERS, BackdropScrim.middleFor(tones, dark = true), 0.001f)
        // And on a light page the black parts count in the same way.
        assertEquals(0.8f, BackdropScrim.middleFor(tones, dark = false), 0.001f)
    }

    @Test
    fun aFewStrayPixelsDoNotDeepenIt() {
        val tones = Tones.of(IntArray(100) { if (it < 5) grey(255) else grey(40) })
        assertEquals(BackdropScrim.DARK_MIDDLE, BackdropScrim.middleFor(tones, dark = true), 0.001f)
    }

    @Test
    fun halfBrightTextKeepsItsContrastOverAnyGrey() {
        for (level in 0..255 step 5) {
            val tones = Tones.of(IntArray(10) { grey(level) })
            val middle = BackdropScrim.middleFor(tones, dark = true)
            // White over the scrimmed picture at half opacity, blended on the screen's scale.
            val behind = (1f - middle) * tones.brightest
            val text = 0.5f + 0.5f * behind
            val ratio = (luminance(text) + 0.05f) / (luminance(behind) + 0.05f)
            assertTrue("grey $level gave $ratio", ratio >= 4.4f)
        }
    }

    private fun luminance(tone: Float) = if (tone <= 0.04045f) tone / 12.92f else ((tone + 0.055f) / 1.055f).pow(2.4f)
}
