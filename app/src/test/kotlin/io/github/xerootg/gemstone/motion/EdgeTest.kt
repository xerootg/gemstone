package io.github.xerootg.gemstone.motion

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class EdgeTest {
    @Test
    fun theBandStartsAtHalfTheFingerAndStiffens() {
        val limit = 300f
        assertEquals(0.5f, RubberBand.offset(2f, limit) / 2f, 0.01f)
        var last = 0f
        var lastGain = Float.MAX_VALUE
        for (step in 1..400) {
            val shown = RubberBand.offset(step * 10f, limit)
            assertTrue("rises with the pull", shown > last)
            assertTrue("never reaches its limit", shown < limit)
            val gain = shown - last
            assertTrue("each bit of pull moves it less", gain <= lastGain + 1e-4f)
            last = shown
            lastGain = gain
        }
    }

    @Test
    fun theBandGivesTheSameBothWaysAndNothingWithNoRoom() {
        assertEquals(-RubberBand.offset(120f, 300f), RubberBand.offset(-120f, 300f), 0f)
        assertEquals(0f, RubberBand.offset(0f, 300f), 0f)
        assertEquals(0f, RubberBand.offset(50f, 0f), 0f)
    }

    @Test
    fun pullUndoesTheOffset() {
        for (pull in listOf(-900f, -40f, 0f, 3f, 250f, 1200f)) {
            assertEquals(pull, RubberBand.pull(RubberBand.offset(pull, 300f), 300f), 0.05f * maxOf(1f, abs(pull)))
        }
    }

    @Test
    fun aSlowReleaseRestsOnTheNearerStep() {
        assertEquals(11, GemRelease.target(10.6f, 0f, 300f))
        assertEquals(10, GemRelease.target(10.4f, -100f, 300f))
        // A strip that skips sooner than half way.
        assertEquals(1, GemRelease.target(0.3f, 0f, 300f, reach = 0.25f))
        assertEquals(-1, GemRelease.target(-0.3f, 0f, 300f, reach = 0.25f))
        assertEquals(0, GemRelease.target(0.2f, 0f, 300f, reach = 0.25f))
    }

    @Test
    fun aFlickGoesOnItsWayAndAFlickBackCallsItOff() {
        assertEquals(11, GemRelease.target(10.1f, 500f, 300f))
        assertEquals(10, GemRelease.target(10.9f, -500f, 300f))
        // From exactly on a step, a flick still carries on to the next.
        assertEquals(11, GemRelease.target(10f, 500f, 300f))
        assertEquals(9, GemRelease.target(10f, -500f, 300f))
        // Dragged on past the skip, flicked back: stays.
        assertEquals(0, GemRelease.target(0.4f, -500f, 300f, reach = 0.25f))
    }

    @Test
    fun aFinishRunsOutWhatIsLeftAtTheStepsPace() {
        val whole = GemRelease.finishMillis(1f)
        assertEquals(GemMotion.frames(GemRelease.StepFrames), whole)
        assertEquals(whole / 2f, GemRelease.finishMillis(0.5f).toFloat(), 1f)
        assertEquals(whole / 4f, GemRelease.finishMillis(-0.25f).toFloat(), 1f)
        assertEquals(0, GemRelease.finishMillis(0f))
        assertEquals(GemMotion.frames(GemRelease.StepFrames), GemRelease.settle<Float>().durationMillis)
        assertEquals(Settle.Soft, GemRelease.settle<Float>().easing)
    }

    @Test
    fun aMoveWithAStepOfItsOwnRunsOutAtThatPaceAndNeverUnderItsFloor() {
        val whole = GemRelease.finishMillis(1f, stepFrames = 30, floorFrames = 6)
        assertEquals(GemMotion.frames(30), whole)
        assertEquals(whole * 0.6f, GemRelease.finishMillis(-0.6f, 30, 6).toFloat(), 1f)
        // A sliver left takes the floor, not a share of the step.
        assertEquals(GemMotion.frames(6), GemRelease.finishMillis(0.05f, 30, 6))
        assertEquals(GemMotion.frames(6), GemRelease.finishMillis(0f, 30, 6))
        val spec = GemRelease.finish<Float>(0.5f, Settle.Firm, 30, 6)
        assertEquals(GemMotion.frames(30) / 2f, spec.durationMillis.toFloat(), 1f)
        assertEquals(Settle.Firm, spec.easing)
    }

    private fun edge() = EdgeEffect().apply { viewport = IntSize(1000, 2000) }

    @Test
    fun theLeftoverIsHandedOnUnchangedThenMovesTheContent() {
        val edge = edge()
        var handed = Offset.Zero
        // A list already at its top takes none of a downward drag.
        val consumed = edge.applyToScroll(Offset(0f, 40f), NestedScrollSource.UserInput) { handed = it; Offset.Zero }
        assertEquals(Offset(0f, 40f), handed)
        assertEquals(Offset(0f, 40f), consumed)
        assertEquals(RubberBand.offset(40f, 2000f * RubberBand.ListReach), edge.offset.y, 0.001f)
        assertEquals("only along the list's own axis", 0f, edge.offset.x, 0f)
        assertTrue(edge.isInProgress)
    }

    @Test
    fun aDragBackUndoesThePullBeforeScrolling() {
        val edge = edge()
        edge.applyToScroll(Offset(0f, 100f), NestedScrollSource.UserInput) { Offset.Zero }
        var handed: Offset? = null
        // Back by less than the pull: the list itself is offered nothing of it.
        edge.applyToScroll(Offset(0f, -60f), NestedScrollSource.UserInput) { handed = it; it }
        assertEquals(Offset.Zero, handed)
        assertEquals(RubberBand.offset(40f, 2000f * RubberBand.ListReach), edge.offset.y, 0.01f)
        // Back by more: the rest scrolls the list, and the content is home.
        edge.applyToScroll(Offset(0f, -100f), NestedScrollSource.UserInput) { handed = it; it }
        assertEquals(-60f, handed!!.y, 0.01f)
        assertEquals(0f, edge.offset.y, 0.001f)
    }

    @Test
    fun aFlingNeverPulls() {
        val edge = edge()
        val consumed = edge.applyToScroll(Offset(0f, 80f), NestedScrollSource.SideEffect) { Offset.Zero }
        assertEquals(Offset.Zero, consumed)
        assertEquals(Offset.Zero, edge.offset)
    }

    @Test
    fun letGoTheReleaseIsStillHandedOn() = runBlocking {
        val edge = edge()
        edge.applyToScroll(Offset(0f, 80f), NestedScrollSource.UserInput) { Offset.Zero }
        var handed: Velocity? = null
        edge.applyToFling(Velocity(0f, 900f)) { handed = it; it }
        assertEquals(Velocity(0f, 900f), handed)
        // Not on screen, so there is nothing to ease: it is simply home.
        assertFalse(edge.isInProgress)
    }

    @Test
    fun everyFactoryIsTheSameFactory() {
        assertEquals(GemOverscrollFactory(), GemOverscrollFactory())
        assertEquals(GemOverscrollFactory().hashCode(), GemOverscrollFactory().hashCode())
        assertTrue(GemOverscrollFactory().createOverscrollEffect() is EdgeEffect)
    }
}
