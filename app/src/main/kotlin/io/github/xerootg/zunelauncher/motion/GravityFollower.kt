package io.github.xerootg.zunelauncher.motion

import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Follows which way is up, as gravity and accelerometer sensors report it. Only its direction
 * counts, not its strength. Up alone cannot see the device turn about the vertical, so held
 * upright and turned left or right this shows nothing; [OrientationFollower] is used where the
 * device can report its whole orientation.
 *
 * [raw] says the readings come straight from an accelerometer, with the hand's shake and every
 * push in them; they are smoothed first. A gravity sensor has done that already.
 */
class GravityFollower(private val raw: Boolean) : TiltFollower() {
    private var realX = 0f
    private var realY = 0f
    private var realZ = 0f
    private var restX = 0f
    private var restY = 0f
    private var restZ = 0f

    override fun see(values: FloatArray, seconds: Float): Boolean = see(values[0], values[1], values[2], seconds)

    fun see(ax: Float, ay: Float, az: Float, seconds: Float): Boolean {
        val length = sqrt(ax * ax + ay * ay + az * az)
        // Falling, or a reading with no sense in it (some sensors send NaN): there is no up to
        // measure from, and taking it would leave the follower turned for good.
        if (!length.isFinite() || length < MinUp) return false
        val x = ax / length
        val y = ay / length
        val z = az / length
        if (!started) {
            started = true
            realX = x
            realY = y
            realZ = z
            land()
            return false
        }
        followWhileStill(seconds)
        if (raw) {
            val k = 1f - exp(-seconds.coerceAtLeast(0f) / RawSmoothing)
            realX += (x - realX) * k
            realY += (y - realY) * k
            realZ += (z - realZ) * k
        } else {
            realX = x
            realY = y
            realZ = z
        }
        return opens()
    }

    override fun follow(share: Float) {
        restX += (realX - restX) * share
        restY += (realY - restY) * share
        restZ += (realZ - restZ) * share
        val length = sqrt(restX * restX + restY * restY + restZ * restZ)
        if (length > 0f) {
            restX /= length
            restY /= length
            restZ /= length
        }
    }

    override fun land() {
        restX = realX
        restY = realY
        restZ = realZ
    }

    // The turn carrying the resting up onto the real one is about their cross product. Up seen
    // in the device's axes turns the opposite way to the device, so this axis is the device's
    // own movement reversed, which is the way the screen keeps toward its old place.
    override fun measure() {
        val cx = restY * realZ - restZ * realY
        val cy = restZ * realX - restX * realZ
        val cz = restX * realY - restY * realX
        val sin = sqrt(cx * cx + cy * cy + cz * cz)
        // Exactly the same, or exactly opposite, there is no axis to turn about and following
        // cannot close the gap; either way the resting up should simply land.
        if (!(sin > 1e-6f)) {
            axisX = 0f
            axisY = 0f
            axisZ = 0f
            angle = 0f
            return
        }
        axisX = cx / sin
        axisY = cy / sin
        axisZ = cz / sin
        angle = atan2(sin, restX * realX + restY * realY + restZ * realZ)
    }

    private companion object {
        /** Seconds of smoothing for raw accelerometer readings, which carry shake and pushes. */
        const val RawSmoothing = 0.15f

        /** Readings shorter than this, in m/s², carry no direction worth using. */
        const val MinUp = 1f
    }
}
