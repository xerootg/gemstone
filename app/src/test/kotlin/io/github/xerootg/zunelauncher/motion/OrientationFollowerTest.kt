package io.github.xerootg.zunelauncher.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class OrientationFollowerTest {
    private val step = 1f / 60f
    private val capDegrees = 5f

    /** A unit quaternion, w first, for a turn of [degrees] about the unit axis [x], [y], [z]. */
    private class Q(val w: Float, val x: Float, val y: Float, val z: Float) {
        /** This turn, then [o] about this one's own (the device's) axes. */
        operator fun times(o: Q) = Q(
            w * o.w - x * o.x - y * o.y - z * o.z,
            w * o.x + x * o.w + y * o.z - z * o.y,
            w * o.y - x * o.z + y * o.w + z * o.x,
            w * o.z + x * o.y - y * o.x + z * o.w,
        )

        /** Up as a gravity sensor reports it, in the device's axes, for this orientation. */
        fun up(): FloatArray {
            // The room's up taken into the device's axes: the inverse turn.
            val c = Q(w, -x, -y, -z) * Q(0f, 0f, 0f, 9.81f) * this
            return floatArrayOf(c.x, c.y, c.z)
        }
    }

    private fun turn(degrees: Float, x: Float, y: Float, z: Float): Q {
        val half = Math.toRadians(degrees / 2.0).toFloat()
        return Q(cos(half), x * sin(half), y * sin(half), z * sin(half))
    }

    private val flat = Q(1f, 0f, 0f, 0f)

    // Held upright in portrait: the device's top edge points at the sky.
    private val upright = turn(90f, 1f, 0f, 0f)

    private fun OrientationFollower.hold(q: Q, seconds: Float = step) = see(q.w, q.x, q.y, q.z, seconds)

    private fun TiltFollower.degrees() = Math.toDegrees(hypot(turnX, turnY).toDouble()).toFloat()

    private fun Float.degrees() = Math.toDegrees(toDouble()).toFloat()

    private fun TiltFollower.settle(): Int {
        var updates = 0
        while (step()) updates++
        return updates + 1
    }

    private fun started(q: Q) = OrientationFollower().also { it.hold(q, seconds = 0f) }

    @Test
    fun theFirstReadingIsWhereTheDeviceRests() {
        val follower = OrientationFollower()
        assertFalse(follower.hold(upright, seconds = 0f))
        assertFalse(follower.step())
        assertEquals(0f, follower.degrees(), 0f)
    }

    @Test
    fun uprightAndTurnedAboutTheVerticalTurnsAboutTheScreensVerticalAxis() {
        val follower = started(upright)
        // Ten degrees about the room's vertical, which is the device's y axis when upright.
        assertTrue(follower.hold(turn(10f, 0f, 0f, 1f) * upright))
        assertTrue(follower.step())
        assertEquals(0f, follower.turnX.degrees(), 1e-3f)
        // A tenth of the way followed first: 0.3 of the 9 degrees left.
        assertEquals(2.7f, kotlin.math.abs(follower.turnY.degrees()), 0.01f)
    }

    @Test
    fun aTipTurnsTheScreenAsTheGravityFollowerDoes() {
        // Tips about axes square to up, the movements up alone sees in full.
        val tips = listOf(
            turn(45f, 1f, 0f, 0f) to turn(10f, 1f, 0f, 0f),
            flat to turn(10f, 0f, 1f, 0f),
            flat to turn(-8f, 0.6f, 0.8f, 0f),
            upright to turn(7f, 1f, 0f, 0f),
        )
        for ((from, by) in tips) {
            val orientation = started(from)
            val gravity = GravityFollower(raw = false)
            val a = from.up()
            val b = (from * by).up()
            gravity.see(a[0], a[1], a[2], 0f)
            assertTrue(orientation.hold(from * by))
            assertTrue(gravity.see(b[0], b[1], b[2], step))
            orientation.step()
            gravity.step()
            assertEquals(gravity.turnX, orientation.turnX, 1e-4f)
            assertEquals(gravity.turnY, orientation.turnY, 1e-4f)
        }
    }

    @Test
    fun turnedAboutTheAxisThroughTheScreenShowsNothingAndLeavesNoGap() {
        val follower = started(upright)
        val steered = upright * turn(20f, 0f, 0f, 1f)
        assertTrue(follower.hold(steered))
        while (follower.step()) assertEquals(0f, follower.degrees(), 0f)
        // A 5 degree tip now turns exactly as from a fresh start: 0.3 of the 4.5 left after one
        // update, about the axis tipped, with nothing left over from the steering.
        assertTrue(follower.hold(steered * turn(5f, 1f, 0f, 0f)))
        assertTrue(follower.step())
        assertEquals(1.35f, kotlin.math.abs(follower.turnX.degrees()), 0.01f)
        assertEquals(0f, follower.turnY.degrees(), 1e-3f)
    }

    @Test
    fun aSteerTooSmallToStartAnythingIsNotLeftBehind() {
        val follower = started(upright)
        val steered = upright * turn(1.5f, 0f, 0f, 1f)
        assertFalse(follower.hold(steered))
        // Held still for a second, the resting orientation catches up on its own.
        repeat(60) { assertFalse(follower.hold(steered)) }
        assertTrue(follower.hold(steered * turn(5f, 0f, 1f, 0f)))
        assertTrue(follower.step())
        assertEquals(0f, follower.turnX.degrees(), 1e-3f)
        assertEquals(1.35f, kotlin.math.abs(follower.turnY.degrees()), 0.01f)
    }

    @Test
    fun flatOnATableAndSpunShowsNothing() {
        val follower = started(flat)
        assertTrue(follower.hold(turn(40f, 0f, 0f, 1f)))
        while (follower.step()) assertEquals(0f, follower.degrees(), 0f)
        assertEquals(0f, follower.degrees(), 0f)
    }

    @Test
    fun theTurnIsCappedAtFiveDegrees() {
        val follower = started(upright)
        follower.hold(upright * turn(60f, 1f, 0f, 0f))
        follower.step()
        assertEquals(capDegrees, follower.degrees(), 0.001f)
    }

    @Test
    fun theSnapMatchesTheGravityFollower() {
        val over = started(upright)
        // 2.2 degrees, less a tenth on the first update, is 0.594 degrees of turn: just over.
        assertTrue(over.hold(upright * turn(2.2f, 1f, 0f, 0f)))
        assertTrue(over.step())
        assertEquals(0.594f, over.degrees(), 0.01f)

        val under = started(upright)
        // 1.5 degrees would be 0.45 degrees of turn, under the snap.
        assertFalse(under.hold(upright * turn(1.5f, 1f, 0f, 0f)))
        assertFalse(under.step())
        assertEquals(0f, under.degrees(), 0f)
    }

    @Test
    fun heldStillTheScreenSettlesFlatInAboutTwentyTwoUpdatesFromTheCap() {
        val follower = started(upright)
        follower.hold(upright * turn(16.7f / 0.9f, 0f, 1f, 0f))
        assertEquals(22f, follower.settle().toFloat(), 1.5f)
        assertEquals(0f, follower.turnX, 0f)
        assertEquals(0f, follower.turnY, 0f)
    }

    @Test
    fun aSlowSteadyDriftNeverTurnsTheScreen() {
        // Far worse than a gyroscope drifts: a tenth of a degree every reading, sixty readings a
        // second, for a minute, about a slanted axis with a part in the screen.
        val follower = started(upright)
        var pose = upright
        val drift = turn(0.1f, 0.6f, 0f, 0.8f)
        repeat(60 * 60) {
            pose *= drift
            assertFalse(follower.hold(pose))
            assertEquals(0f, follower.degrees(), 0f)
        }
        // And a real movement after it still turns the screen: 2.7 degrees for 10 of movement,
        // give or take the drift's own degree of gap, which is too small to show on its own.
        assertTrue(follower.hold(pose * turn(10f, 1f, 0f, 0f)))
        assertTrue(follower.step())
        assertEquals(2.7f, follower.degrees(), 0.3f)
    }

    @Test
    fun aQuaternionAndItsNegativeAreTheSameOrientation() {
        val follower = started(upright)
        assertFalse(follower.see(-upright.w, -upright.x, -upright.y, -upright.z, step))
        assertFalse(follower.step())
        assertEquals(0f, follower.degrees(), 0f)
    }

    @Test
    fun aReadingWithNoSenseInItIsIgnored() {
        val follower = started(upright)
        assertFalse(follower.see(Float.NaN, 0f, 0f, 0f, step))
        assertFalse(follower.see(0f, Float.POSITIVE_INFINITY, 0f, 0f, step))
        assertFalse(follower.see(0f, 0f, 0f, 0f, step))
        assertFalse(follower.step())
        assertEquals(0f, follower.degrees(), 0f)
        assertTrue(follower.hold(upright * turn(10f, 1f, 0f, 0f)))
        assertTrue(follower.step())
        assertEquals(2.7f, follower.degrees(), 0.05f)
    }

    @Test
    fun theSensorsThreeValueFormFillsInW() {
        val q = upright * turn(10f, 0f, 1f, 0f)
        val four = started(upright)
        val three = started(upright)
        four.see(floatArrayOf(q.x, q.y, q.z, q.w), step)
        three.see(floatArrayOf(q.x, q.y, q.z), step)
        four.step()
        three.step()
        assertEquals(four.turnX, three.turnX, 1e-4f)
        assertEquals(four.turnY, three.turnY, 1e-4f)
    }
}
