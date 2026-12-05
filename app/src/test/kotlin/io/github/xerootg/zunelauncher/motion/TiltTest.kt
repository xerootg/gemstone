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
    private fun GravityFollower.hold(forward: Float, side: Float = 0f, seconds: Float = step): Boolean {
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
        val follower = GravityFollower(raw = false)
        assertFalse(follower.hold(forward = 60f, side = 10f, seconds = 0f))
        assertFalse(follower.step())
        assertEquals(0f, follower.turnX, 0f)
        assertEquals(0f, follower.turnY, 0f)
    }

    @Test
    fun theTurnIsAShareOfTheGap() {
        val follower = GravityFollower(raw = false)
        follower.hold(45f, seconds = 0f)
        assertTrue(follower.hold(55f))
        // A step moves the resting direction a tenth of the way first: 9 degrees of gap remain,
        // and the screen turns 0.3 of that.
        assertTrue(follower.step())
        assertEquals(2.7f, follower.degrees(), 0.05f)
    }

    @Test
    fun aMovementJustOverTheSnapTurnsTheScreen() {
        val follower = GravityFollower(raw = false)
        follower.hold(30f, seconds = 0f)
        // 2.2 degrees, less a tenth on the first update, is 0.59 degrees of turn: just over.
        assertTrue(follower.hold(32.2f))
        assertTrue(follower.step())
        assertEquals(0.594f, follower.degrees(), 0.01f)
    }

    @Test
    fun theTurnIsCappedAtFiveDegrees() {
        val follower = GravityFollower(raw = false)
        follower.hold(10f, seconds = 0f)
        follower.hold(70f)
        follower.step()
        assertEquals(capDegrees, follower.degrees(), 0.001f)
    }

    @Test
    fun heldStillTheScreenSettlesFlatInAboutTwentyTwoUpdatesFromTheCap() {
        val follower = GravityFollower(raw = false)
        follower.hold(30f, seconds = 0f)
        // Just enough movement that the first update is at the cap.
        follower.hold(30f + 16.7f / 0.9f)
        val updates = follower.settle()
        assertEquals(22f, updates.toFloat(), 1.5f)
        assertEquals(0f, follower.turnX, 0f)
        assertEquals(0f, follower.turnY, 0f)
    }

    @Test
    fun afterASettleTheRestingDirectionIsWhereTheDeviceIs() {
        for (onward in listOf(1.5f, -1.5f)) {
            val follower = GravityFollower(raw = false)
            follower.hold(30f, seconds = 0f)
            follower.hold(40f)
            follower.settle()
            // A further small movement either way is as far under the snap as from a fresh start.
            assertFalse(follower.hold(40f + onward))
            assertFalse(follower.step())
            assertEquals(0f, follower.degrees(), 0f)
        }
    }

    @Test
    fun twoHalfUpdatesAreOneWholeOne() {
        val whole = GravityFollower(raw = false)
        val halves = GravityFollower(raw = false)
        for (follower in listOf(whole, halves)) {
            follower.hold(30f, seconds = 0f)
            follower.hold(40f)
        }
        whole.step()
        halves.step(0.5f)
        halves.step(0.5f)
        assertEquals(whole.turnX, halves.turnX, 1e-5f)
        assertEquals(whole.turnY, halves.turnY, 1e-5f)
    }

    @Test
    fun aReadingWithNoSenseInItIsIgnored() {
        val follower = GravityFollower(raw = false)
        follower.hold(30f, seconds = 0f)
        assertFalse(follower.see(Float.NaN, 0f, g, step))
        assertFalse(follower.see(Float.POSITIVE_INFINITY, 0f, g, step))
        assertFalse(follower.see(0f, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, step))
        assertFalse(follower.step())
        assertEquals(0f, follower.degrees(), 0f)
        // And it still turns for a real movement afterwards.
        assertTrue(follower.hold(40f))
        assertTrue(follower.step())
        assertEquals(2.7f, follower.degrees(), 0.05f)
        follower.settle()
        assertEquals(0f, follower.degrees(), 0f)
    }

    @Test
    fun aSmallMovementDoesNotTurnTheScreenAtAll() {
        val follower = GravityFollower(raw = false)
        follower.hold(30f, seconds = 0f)
        // 1.5 degrees of movement would be 0.45 degrees of turn, under the snap.
        assertFalse(follower.hold(31.5f))
        assertFalse(follower.step())
        assertEquals(0f, follower.turnX, 0f)
    }

    @Test
    fun aSlowTipNeverBuildsIntoASwing() {
        val follower = GravityFollower(raw = false)
        follower.hold(30f, seconds = 0f)
        // A tenth of a degree a reading: the resting direction keeps up while the screen is
        // still, so the gap stays far under the snap and nothing pops.
        for (i in 1..300) {
            assertFalse(follower.hold(30f + i * 0.1f))
            assertEquals(0f, follower.degrees(), 0f)
        }
        // A brisk movement still swings the screen.
        assertTrue(follower.hold(80f))
        assertTrue(follower.step())
        assertEquals(capDegrees, follower.degrees(), 0.001f)
    }

    @Test
    fun theTurnFollowsTheAxisTheDeviceTipsAbout() {
        val forward = GravityFollower(raw = false)
        forward.hold(45f, seconds = 0f)
        forward.hold(55f)
        forward.step()
        // Standing the screen up turns up the other way about the right-pointing axis.
        assertTrue(forward.turnX < 0f)
        assertEquals(0f, forward.turnY, 1e-4f)

        val sideways = GravityFollower(raw = false)
        sideways.hold(0f, side = 0f, seconds = 0f)
        sideways.hold(0f, side = 10f)
        sideways.step()
        assertEquals(0f, sideways.turnX, 1e-4f)
        assertTrue(sideways.turnY > 0f)
    }

    @Test
    fun turningLikeASteeringWheelDoesNothing() {
        val follower = GravityFollower(raw = false)
        // Held upright, up runs along the screen; turn the device 20 degrees in its own plane.
        follower.see(0f, g, 0f, 0f)
        val a = Math.toRadians(20.0).toFloat()
        follower.see(-g * sin(a), g * cos(a), 0f, step)
        while (follower.step()) assertEquals(0f, follower.degrees(), 0f)
    }

    @Test
    fun aTipAfterTurningIntoLandscapeTurnsAboutTheRightAxis() {
        val follower = GravityFollower(raw = false)
        // Upright, then turned a quarter in the screen's own plane: nothing shows, but the
        // resting direction follows all the way round.
        follower.see(0f, g, 0f, 0f)
        assertTrue(follower.see(-g, 0f, 0f, step))
        while (follower.step()) assertEquals(0f, follower.degrees(), 0f)
        // Now tip 5 degrees about the device's y axis: 0.3 of the 4.5 left after one update.
        val a = Math.toRadians(5.0).toFloat()
        assertTrue(follower.see(-g * cos(a), 0f, g * sin(a), step))
        assertTrue(follower.step())
        assertEquals(0f, Math.toDegrees(follower.turnX.toDouble()).toFloat(), 1e-3f)
        assertEquals(1.35f, Math.toDegrees(follower.turnY.toDouble()).toFloat(), 0.01f)
    }

    @Test
    fun onlyTheDirectionOfUpCounts() {
        val follower = GravityFollower(raw = false)
        follower.see(0f, 0f, g, 0f)
        assertFalse(follower.see(0f, 0f, 2f * g, step))
        assertFalse(follower.step())
    }

    @Test
    fun rawReadingsSmoothOutAPush() {
        val follower = GravityFollower(raw = true)
        follower.see(0f, 0f, g, 0f)
        // One sharp sideways push of a third of a g, then back to rest.
        follower.see(g / 3f, 0f, g, step)
        follower.step()
        // Smoothed over 0.15 seconds, a thirtieth of a second of push moves up a fifth of the
        // way toward it: 0.98 degrees of turn, where the unsmoothed push would give 4.9.
        assertEquals(0.98f, follower.degrees(), 0.02f)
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
        assertEquals(-300f, ZuneMotion.depthOf(ZuneMotion.depthScale(-300f)), 0.01f)
        assertEquals(0f, ZuneMotion.depthOf(1f), 0f)
    }

    @Test
    fun drawnShifts() {
        // The page header, 64 units in front of the content: about 6 units, the other way.
        assertEquals(-5.98f, Card.drawnShift(-64f, capDegrees), 0.01f)
        // Home's menu at the back, 80 units behind.
        assertEquals(6.48f, Card.drawnShift(80f, capDegrees), 0.01f)
        // Home's quick list at the back, 25 units behind: inside the 2.4 units its tiles keep
        // from the screen's edge.
        assertEquals(2.13f, Card.drawnShift(25f, capDegrees), 0.01f)
        assertEquals(0f, Card.drawnShift(0f, capDegrees), 0f)
    }

    @Test
    fun theCameraSitsAtTheViewingDistance() {
        // On a screen 1088 pixels wide a unit is 4 pixels: 1000 units is 4000 pixels.
        assertEquals(4000f / 72f, Card.cameraDistance(1088f), 0.001f)
    }
}
