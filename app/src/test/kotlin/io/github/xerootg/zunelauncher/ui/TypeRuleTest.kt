package io.github.xerootg.zunelauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TypeRuleTest {
    private val near = 0.05f

    @Test
    fun onePointIsFourThirdsOfAUnitOnAnyScreen() {
        // The ramp is written at two sp a point, so 2 sp must come to 4/3 of a unit.
        assertEquals(4f / 3f, TypeRule.emUnits(2f), 1e-6f)
        for (widthDp in listOf(320f, 360f, 411.4f, 600f)) {
            val unitDp = widthDp / 272f
            // sp in dp is fontScale; one sp in units is that over the unit.
            assertEquals(2f / 3f, TypeRule.fontScale(unitDp) / unitDp, 1e-6f)
        }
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
        assertEquals(94.5f, TypeRule.baselineBelow(70f, 34f), near)
        assertEquals(31.0f, TypeRule.baselineBelow(8f, 32f), near)
        assertEquals(39.9f, TypeRule.baselineBelow(14f, 36f), near)
        assertEquals(48.8f, TypeRule.baselineBelow(33f, 22f), near)
    }

    @Test
    fun theGiantHeaderHasAnEmOfAbout171Units() {
        // 120 points shown 64 units in front of the page: about 171 units to the em.
        assertEquals(170.9f, TypeRule.emUnits(ZuneType.Giant.fontSize.value), 0.5f)
    }

    @Test
    fun aTextIsMovedByTheDifferenceBetweenItsBaselineAndTheTarget() {
        assertEquals(10, TypeRule.shift(40f, 30))
        assertEquals(0, TypeRule.shift(30.4f, 30))
        // A baseline already below the target moves the text up, past the top of its room.
        assertEquals(-5, TypeRule.shift(25f, 30))
    }
}
