package io.github.xerootg.zunelauncher.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class TiltTest {
    private val g = 9.81f
    private val step = 1f / 30f
    private val capDegrees = 5f

    /**
     * Feeds which way is up for a device whose screen is turned up from lying flat by [forward]
     * degrees and whose right edge is raised by [side] degrees.
     */
    private fun TiltFollower.hold(forward: Float, side: Float = 0f, seconds: Float = step): Boolean {
        val s = Math.toRadians(side.toDouble()).toFloat()
        val f = Math.toRadians(forward.toDouble()).toFloat()
        return see(g * sin(s), g * cos(s) * sin(f), g * cos(s) * cos(f), seconds)
    }

    private fun TiltFollower.degrees() = Math.toDegrees(hypot(turnX, turnY).toDouble()).toFloat()

    /** Steps until the screen is flat, and says how many updates that took. */
    private fun TiltFollower.settle(): Int {
        var updates = 0
        while (step()) updates++
        return updates + 1
    }

    @Test
    fun theFirstReadingIsWhereTheDeviceRests() {
        val follower = TiltFollower(raw = false)
        assertFalse(follower.hold(forward = 60f, side = 10f, seconds = 0f))
        assertFalse(follower.step())
        assertEquals(0f, follower.turnX, 0f)
        assertEquals(0f, follower.turnY, 0f)
    }

    @Test
    fun theTurnIsAShareOfTheGap() {
        val follower = TiltFollower(raw = false)
        follower.hold(45f, seconds = 0f)
        assertTrue(follower.hold(55f))
        // A step moves the resting direction a tenth of the way first: 9 degrees of gap remain.
        assertTrue(follower.step())
        assertEquals(TiltFollower.Gain * 9f, follower.degrees(), 0.05f)
    }

    @Test
    fun theTurnIsCappedAtFiveDegrees() {
        val follower = TiltFollower(raw = false)
        follower.hold(10f, seconds = 0f)
        follower.hold(70f)
        follower.step()
        assertEquals(capDegrees, follower.degrees(), 0.001f)
    }

    @Test
    fun heldStillTheScreenSettlesFlatInAboutTwentyOneUpdatesFromTheCap() {
        val follower = TiltFollower(raw = false)
        follower.hold(30f, seconds = 0f)
        // Just enough movement that the first update is at the cap.
        follower.hold(30f + 16.7f / 0.9f)
        val updates = follower.settle()
        assertEquals(22f, updates.toFloat(), 1.5f)
        assertEquals(0f, follower.turnX, 0f)
        assertEquals(0f, follower.turnY, 0f)
    }

    @Test
    fun aSmallMovementDoesNotTurnTheScreenAtAll() {
        val follower = TiltFollower(raw = false)
        follower.hold(30f, seconds = 0f)
        // 1.5 degrees of movement would be 0.45 degrees of turn, under the snap.
        assertFalse(follower.hold(31.5f))
        assertFalse(follower.step())
        assertEquals(0f, follower.turnX, 0f)
    }

    @Test
    fun theTurnFollowsTheAxisTheDeviceTipsAbout() {
        val forward = TiltFollower(raw = false)
        forward.hold(45f, seconds = 0f)
        forward.hold(55f)
        forward.step()
        // Standing the screen up turns up the other way about the right-pointing axis.
        assertTrue(forward.turnX < 0f)
        assertEquals(0f, forward.turnY, 1e-4f)

        val sideways = TiltFollower(raw = false)
        sideways.hold(0f, side = 0f, seconds = 0f)
        sideways.hold(0f, side = 10f)
        sideways.step()
        assertEquals(0f, sideways.turnX, 1e-4f)
        assertTrue(sideways.turnY > 0f)
    }

    @Test
    fun turningLikeASteeringWheelDoesNothing() {
        val follower = TiltFollower(raw = false)
        // Held upright, up runs along the screen; turn the device 20 degrees in its own plane.
        follower.see(0f, g, 0f, 0f)
        val a = Math.toRadians(20.0).toFloat()
        assertFalse(follower.see(-g * sin(a), g * cos(a), 0f, step))
        assertFalse(follower.step())
    }

    @Test
    fun onlyTheDirectionOfUpCounts() {
        val follower = TiltFollower(raw = false)
        follower.see(0f, 0f, g, 0f)
        assertFalse(follower.see(0f, 0f, 2f * g, step))
        assertFalse(follower.step())
    }

    @Test
    fun rawReadingsSmoothOutAPush() {
        val follower = TiltFollower(raw = true)
        follower.see(0f, 0f, g, 0f)
        // One sharp sideways push of a third of a g, then back to rest.
        follower.see(g / 3f, 0f, g, step)
        follower.step()
        assertTrue(follower.degrees() < 1.5f)
    }

    @Test
    fun aTurnedScreenSwapsTheAxes() {
        assertEquals(1f, TiltFollower.screenX(1f, 2f, 0), 0f)
        assertEquals(2f, TiltFollower.screenY(1f, 2f, 0), 0f)
        assertEquals(-2f, TiltFollower.screenX(1f, 2f, 1), 0f)
        assertEquals(1f, TiltFollower.screenY(1f, 2f, 1), 0f)
        assertEquals(-1f, TiltFollower.screenX(1f, 2f, 2), 0f)
        assertEquals(-2f, TiltFollower.screenY(1f, 2f, 2), 0f)
        assertEquals(2f, TiltFollower.screenX(1f, 2f, 3), 0f)
        assertEquals(-1f, TiltFollower.screenY(1f, 2f, 3), 0f)
    }

    @Test
    fun depthToShift() {
        // 300 units behind the glass at the full turn: about 26 units, in its own depth.
        assertEquals(26.25f, Card.depthShift(300f, capDegrees), 0.01f)
        assertEquals(0f, Card.depthShift(0f, capDegrees), 0f)
        // In front of the glass it shifts the other way.
        assertEquals(-26.25f, Card.depthShift(-300f, capDegrees), 0.01f)
        assertEquals(-26.25f, Card.depthShift(300f, -capDegrees), 0.01f)
    }

    @Test
    fun depthAndScaleAreInverse() {
        assertEquals(300f, ZuneMotion.depthOf(ZuneMotion.depthScale(300f)), 0.01f)
        assertEquals(1000f, ZuneMotion.depthOf(0.5f), 0.01f)
        assertEquals(0f, ZuneMotion.depthOf(1f), 0f)
    }

    @Test
    fun theCameraSitsAtTheViewingDistance() {
        // On a screen 1088 pixels wide a unit is 4 pixels: 1000 units is 4000 pixels.
        assertEquals(4000f / 72f, Card.cameraDistance(1088f), 0.001f)
    }
}
