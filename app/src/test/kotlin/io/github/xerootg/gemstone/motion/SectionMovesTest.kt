package io.github.xerootg.gemstone.motion

import androidx.compose.animation.core.TweenSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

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

    /**
     * Cut short part way, a slow-start arrival stays exactly where it was shown and runs straight
     * on from there to fully in view one way and fully out the other, never jumping to the change's
     * own curve.
     */
    @Test
    fun aSlowStartArrivalCutShortGoesOnFromWhereItWas() {
        val slow = SectionMoves.SlowStart
        val standard = SectionMoves.Standard
        for (cut in listOf(0.2f, 0.5f, 0.8f)) {
            // Where it stood when cut: unchanged, though the two curves are far apart there.
            assertEquals(slow.at(cut, entering = true), slow.at(cut, entering = true, cutAt = cut))
            assertTrue(abs(slow.at(cut, entering = true).x - standard.at(cut).x) > 5f)
            // The ends are the change's own.
            assertEquals(standard.at(0f), slow.at(0f, entering = true, cutAt = cut))
            assertEquals(standard.at(1f), slow.at(1f, entering = true, cutAt = cut))
            // In between it moves one way only, so a finger dragging it never sees it turn back.
            var last = slow.at(1f, entering = true, cutAt = cut).alpha
            for (step in 19 downTo 0) {
                val now = slow.at(step / 20f, entering = true, cutAt = cut).alpha
                assertTrue("at ${step / 20f} after a cut at $cut", now >= last)
                last = now
            }
        }
        // A standard section has nothing to hand over.
        assertEquals(standard.at(0.5f), standard.at(0.5f, entering = true, cutAt = 0.3f))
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
