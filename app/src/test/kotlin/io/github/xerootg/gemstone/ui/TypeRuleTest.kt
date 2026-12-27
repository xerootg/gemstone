package io.github.xerootg.gemstone.ui

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TypeRuleTest {
    private val near = 0.05f

    /** [sp] of the ramp in canvas units, converted by the app's own sums on a screen [widthDp] wide. */
    private fun unitsOf(sp: Float, widthDp: Float, density: Float = 2.625f): Float {
        val unitDp = widthDp / 272f
        val converted = with(UnitDensity(density, TypeRule.fontScale(unitDp))) { sp.sp.toDp() }
        return converted.value / unitDp
    }

    @Test
    fun theAppsOwnSumsWithTypeAreLinearOnAnyScreen() {
        // From a narrow phone, past the scale where the system's own font curves would take over,
        // to a phone on its side.
        for (widthDp in listOf(320f, 360f, 411.4f, 448f, 600f, 800f, 900f)) {
            assertEquals("a 4 pt line at $widthDp dp", 5.33f, unitsOf(8f, widthDp), near)
            assertEquals("a row name at $widthDp dp", 21.33f, unitsOf(32f, widthDp), near)
            assertEquals("the giant header at $widthDp dp", 170.67f, unitsOf(256f, widthDp), 0.1f)
        }
    }

    /**
     * [sp] of the ramp in canvas units as text really lays it out on a screen [widthDp] wide:
     * through [onCanvas] and then the stock conversion, which is what a text's layout uses.
     */
    private fun drawnUnitsOf(sp: Float, widthDp: Float, density: Float = 2.625f): Float {
        val unitDp = widthDp / 272f
        val scale = TypeRule.fontScale(unitDp)
        val style = TextStyle(fontSize = sp.sp, lineHeight = sp.sp).linearFor(density, scale)
        val drawn = with(Density(density, scale)) { style.fontSize.toDp() }
        val line = with(Density(density, scale)) { style.lineHeight.toDp() }
        assertEquals("line height follows the size at $widthDp dp", drawn.value, line.value, 1e-3f)
        return drawn.value / unitDp
    }

    @Test
    fun drawnTypeKeepsItsShareOfTheWidthOnAnyScreen() {
        // The stock conversion alone would draw large type smaller between about 420 and 816 dp.
        for (widthDp in listOf(320f, 360f, 411.4f, 448f, 600f, 800f, 900f)) {
            assertEquals("a 4 pt line at $widthDp dp", 5.33f, drawnUnitsOf(8f, widthDp), near)
            assertEquals("a row name at $widthDp dp", 21.33f, drawnUnitsOf(32f, widthDp), near)
            assertEquals("the giant header at $widthDp dp", 170.67f, drawnUnitsOf(256f, widthDp), 0.2f)
        }
    }

    @Test
    fun sizesInEmsAreLeftAlone() {
        val style = TextStyle(fontSize = 32.sp, lineHeight = 1.em).linearFor(2.625f, 1.6f)
        assertEquals(1.em, style.lineHeight)
    }

    @Test
    fun spAndPixelsGoBothWays() {
        val density = UnitDensity(3f, TypeRule.fontScale(600f / 272f))
        with(density) {
            assertEquals(44f, 44.sp.toPx().toSp().value, 1e-3f)
            assertEquals(256f * density.fontScale * 3f, 256.sp.toPx(), 1e-2f)
        }
    }

    @Test
    fun densitiesWithTheSameNumbersAreEqual() {
        assertEquals(UnitDensity(2.625f, 1.1f), UnitDensity(2.625f, 1.1f))
        assertEquals(UnitDensity(2.625f, 1.1f).hashCode(), UnitDensity(2.625f, 1.1f).hashCode())
    }

    @Test
    fun aWidePhoneGetsLargerTypeAndANarrowOneSmaller() {
        assertEquals(1.0f, TypeRule.fontScale(408f / 272f), 1e-6f)
        assertEquals(360f / 408f, TypeRule.fontScale(360f / 272f), 1e-6f)
        assertEquals(600f / 408f, TypeRule.fontScale(600f / 272f), 1e-6f)
    }

    @Test
    fun linesHangWithTheirBaselineAnAscentBelowTheirTop() {
        // A 17-point title at 70, a 16-point song name 8 into its row, an 18-point one 14 in,
        // and an 11-point detail 33 in.
        assertEquals(94.5f, TypeRule.baselineBelow(70f, 34f, GemFace.BuiltInAscent), near)
        assertEquals(31.0f, TypeRule.baselineBelow(8f, 32f, GemFace.BuiltInAscent), near)
        assertEquals(39.9f, TypeRule.baselineBelow(14f, 36f, GemFace.BuiltInAscent), near)
        assertEquals(48.8f, TypeRule.baselineBelow(33f, 22f, GemFace.BuiltInAscent), near)
    }

    @Test
    fun theGiantHeaderHasAnEmOfAbout171Units() {
        assertEquals(170.9f, TypeRule.emUnits(GemType.Giant.fontSize.value), 0.5f)
    }

    @Test
    fun aTextIsMovedByTheDifferenceBetweenItsBaselineAndTheTarget() {
        assertEquals(10, TypeRule.shift(40f, 30))
        assertEquals(0, TypeRule.shift(30.4f, 30))
        // A baseline already below the target moves the text up, past the top of its room.
        assertEquals(-5, TypeRule.shift(25f, 30))
    }

    @Test
    fun aTextFieldAndDrawnTextComeOutTheSameSize() {
        // A field lays its text out at the provided density, drawn text at the stock one after
        // onCanvas: the field's plain style must match, or typed text grows past its prompt.
        for (widthDp in listOf(360f, 411.4f, 448f, 600f, 816f)) {
            val density = 2.625f
            val scale = TypeRule.fontScale(widthDp / 272f)
            val field = with(UnitDensity(density, scale)) { GemType.Entry.fontSize.toDp() }
            val drawn = with(Density(density, scale)) { GemType.Entry.linearFor(density, scale).fontSize.toDp() }
            assertEquals("at $widthDp dp", drawn.value, field.value, 0.01f)
        }
    }

    @Test
    fun lettersArePlacedToAFractionOfAPixelAndNothingElseChanges() {
        // Whole-pixel letter widths put a line of 16sp type about one part in a hundred short.
        val plain = GemType.MenuLine
        val placed = plain.unrounded()
        assertEquals(TextMotion.Animated, placed.textMotion)
        assertEquals(plain, placed.copy(textMotion = plain.textMotion))
        // Already placed so: handed back as it is, so a remembered style stays the same object.
        assertTrue(placed.unrounded() === placed)
    }

    @Test
    fun theRampUsesAllSixFaceWeights() {
        val ramp = GemType::class.java.declaredFields
            .filter { it.type == TextStyle::class.java }
            .map { field -> field.isAccessible = true; field.name to field.get(GemType) as TextStyle }
        assertTrue(ramp.size > 40)
        val allowed = FaceSlot.entries.map { it.weight }.toSet()
        for ((name, style) in ramp) {
            assertTrue("$name is set in ${style.fontWeight}", style.fontWeight in allowed)
        }
        val used = ramp.map { it.second.fontWeight }.toSet()
        assertEquals("Every FaceSlot weight should be used in GemType", allowed, used)
    }
}
