package io.github.xerootg.gemstone.ui

import io.github.xerootg.gemstone.motion.SectionMoves
import io.github.xerootg.gemstone.ui.PivotState.Arrival
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** When a section arrives on its own curve, and how an arrival is kept when its change stops. */
class PivotArrivalTest {
    /** One pixel short of its place on a page about a thousand pixels wide, as a change's last frame can land. */
    private val hair = 0.0009f

    @Test
    fun onlyAChangeFromRestBringsTheSectionOnTheRightInOnItsOwnCurve() {
        assertEquals(Arrival(6), Arrival.starting(null, page = 6, current = 5, fraction = 0f, moving = false))
        // Moving back, nothing comes in from the right.
        assertNull(Arrival.starting(null, page = 4, current = 5, fraction = 0f, moving = false))
        // Part way, or with the pages moving, the curves in use are kept.
        assertNull(Arrival.starting(null, page = 6, current = 5, fraction = 0.4f, moving = false))
        assertNull(Arrival.starting(null, page = 6, current = 5, fraction = 0f, moving = true))
    }

    @Test
    fun aChangeTakingOverJustShortOfAnArrivalsPlaceKeepsIt() {
        // The arrival of page 5 is a hair short: the pages stand at 5 less a hair.
        val arriving = Arrival(5)
        assertEquals(arriving, Arrival.starting(arriving, page = 6, current = 5, fraction = -hair, moving = false))
        assertEquals(arriving, Arrival.starting(arriving, page = 6, current = 5, fraction = -hair, moving = true))
    }

    @Test
    fun anArrivalStoppedJustShortOfItsPlaceKeepsWhereItWasShown() {
        val cut = Arrival(5).cut(hair)
        assertEquals(Arrival(5, cutAt = hair), cut)
        // There its own curve still stands well apart from the change's, so dropping it would jump.
        val slow = SectionMoves.SlowStart
        val own = slow.at(hair, entering = true)
        assertTrue(abs(own.x - SectionMoves.Standard.at(hair).x) > 5f)
        assertEquals(own, slow.at(hair, entering = true, cutAt = cut?.cutAt))
    }

    @Test
    fun anArrivalEndsOnlyWhereEveryCurveDrawsItAlike() {
        assertNull(Arrival(5).cut(0f))
        assertNull(Arrival(5).cut(-0.2f))
        assertNull(Arrival(5).cut(1f))
        assertNull(Arrival(5, cutAt = 0.4f).cut(0f))
        // Cut again, it keeps the first place it was cut at.
        assertEquals(Arrival(5, cutAt = 0.4f), Arrival(5, cutAt = 0.4f).cut(0.2f))
    }
}
