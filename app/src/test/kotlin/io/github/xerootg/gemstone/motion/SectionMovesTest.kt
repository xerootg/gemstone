package io.github.xerootg.gemstone.motion

import androidx.compose.animation.core.TweenSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one change of section, and how a pull on the content hands over to it. */
class SectionMovesTest {
    @Test
    fun theChangeIsFourteenFramesFastStartLongSettle() {
        val spec: TweenSpec<Float> = SectionMoves.change()
        assertEquals(GemMotion.frames(14), spec.durationMillis)
        assertSame(Settle.Soft, spec.easing)
        assertEquals(80f, SectionMoves.Slide, 0f)
    }

    @Test
    fun theOldSectionSlidesTowardItsSideAndFadesAsTheNewComesInFromTheOther() {
        val moves = SectionMoves.Standard
        assertEquals(SectionPlacement(0f, 1f), moves.at(0f))
        // Moving on, the old section is behind the place in view and leaves to the left ...
        assertEquals(SectionPlacement(-40f, 0.5f), moves.at(-0.5f))
        assertEquals(SectionPlacement(-80f, 0f), moves.at(-1f))
        // ... while the new one comes in from the right.
        assertEquals(SectionPlacement(40f, 0.5f), moves.at(0.5f))
        assertEquals(SectionPlacement(80f, 0f), moves.at(1f))
        // Further away it stays out of sight at the end of its slide.
        assertEquals(SectionPlacement(80f, 0f), moves.at(2.5f))
    }

    @Test
    fun aSlowStartSectionHoldsBackOnlyWhileArrivingFromTheRight() {
        val slow = SectionMoves.SlowStart
        val standard = SectionMoves.Standard
        // Early in the change the standard curve is already well in; the slow start barely moved.
        val early = 1f - Settle.Soft.transform(0.25f)
        assertTrue(slow.at(early, entering = true).alpha < standard.at(early, entering = true).alpha / 2f)
        // Both start and end in the same places.
        assertEquals(standard.at(1f, entering = true), slow.at(1f, entering = true))
        assertEquals(standard.at(0f, entering = true).x, slow.at(0f, entering = true).x, 0.0001f)
        // Not arriving, leaving to the left, or a standard section: the change's own curve.
        assertEquals(standard.at(early), slow.at(early))
        assertEquals(standard.at(-early, entering = true), slow.at(-early, entering = true))
        assertEquals(standard.at(early), standard.at(early, entering = true))
    }

    @Test
    fun theSettleCurveUndoesItself() {
        for (strength in listOf(40, 50, 60, 100)) {
            val curve = Settle(strength)
            for (step in 0..10) {
                val t = step / 10f
                assertEquals(t, curve.inverse(curve.transform(t)), 0.0001f)
            }
        }
    }

    @Test
    fun letGoFarOrFastItChangesSectionOtherwiseItSettles() {
        val breakPx = 30f
        val fling = 400f
        // Pulled a little, slowly: back into place.
        assertEquals(0, SectionPull.step(-20f, -100f, breakPx, fling))
        assertEquals(0, SectionPull.step(20f, 100f, breakPx, fling))
        // Pulled past the break: left goes on, right goes back.
        assertEquals(1, SectionPull.step(-31f, 0f, breakPx, fling))
        assertEquals(-1, SectionPull.step(31f, 0f, breakPx, fling))
        // Far past it still moves only one section.
        assertEquals(1, SectionPull.step(-300f, 0f, breakPx, fling))
        // A quick flick goes its way however short.
        assertEquals(1, SectionPull.step(-5f, -500f, breakPx, fling))
        assertEquals(-1, SectionPull.step(5f, 500f, breakPx, fling))
        // A flick back against a pull calls it off.
        assertEquals(0, SectionPull.step(-20f, 500f, breakPx, fling))
        // Even from at or past the break, either way.
        assertEquals(0, SectionPull.step(-60f, 500f, breakPx, fling))
        assertEquals(0, SectionPull.step(60f, -500f, breakPx, fling))
        assertEquals(0, SectionPull.step(-30f, 500f, breakPx, fling))
        // Exactly at the break with no flick goes on.
        assertEquals(1, SectionPull.step(-30f, 0f, breakPx, fling))
    }

    @Test
    fun aPullGivesWayAsTheEndOfAListDoes() {
        // Half the finger at first, never past a section change's slide.
        val reach = SectionPull.Reach
        assertEquals(0.5f, RubberBand.offset(0.01f, reach) / 0.01f, 0.001f)
        assertTrue(RubberBand.offset(10_000f, reach) <= reach)
        assertTrue(SectionPull.Break < reach)
    }
}
