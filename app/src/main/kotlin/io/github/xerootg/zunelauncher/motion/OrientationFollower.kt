package io.github.xerootg.zunelauncher.motion

import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Follows the device's whole orientation, as rotation vector sensors report it: a unit
 * quaternion taking the device's axes to the room's. Unlike up alone, this sees every turn,
 * so held upright and turned left or right about the vertical the screen swings too.
 *
 * The gap is the turn from the resting orientation to the real one, in the device's own axes;
 * the resting orientation follows along the shortest turn between the two. A gyroscope-based
 * orientation drifts slowly, but the resting orientation follows within a fraction of a second,
 * so drift only ever leaves a gap far under the snap.
 */
class OrientationFollower : TiltFollower() {
    private var realW = 1f
    private var realX = 0f
    private var realY = 0f
    private var realZ = 0f
    private var restW = 1f
    private var restX = 0f
    private var restY = 0f
    private var restZ = 0f

    // The sensor sends x, y and z, and usually w after them; without it, w is what makes the
    // quaternion unit length.
    override fun see(values: FloatArray, seconds: Float): Boolean {
        val x = values[0]
        val y = values[1]
        val z = values[2]
        val w = if (values.size > 3) values[3] else sqrt((1f - x * x - y * y - z * z).coerceAtLeast(0f))
        return see(w, x, y, z, seconds)
    }

    fun see(qw: Float, qx: Float, qy: Float, qz: Float, seconds: Float): Boolean {
        val length = sqrt(qw * qw + qx * qx + qy * qy + qz * qz)
        // A reading with no sense in it: no orientation to measure from, and taking it would
        // leave the follower turned for good.
        if (!length.isFinite() || length < MinLength) return false
        if (!started) {
            started = true
            setReal(qw / length, qx / length, qy / length, qz / length)
            land()
            return false
        }
        followWhileStill(seconds)
        setReal(qw / length, qx / length, qy / length, qz / length)
        return opens()
    }

    private fun setReal(w: Float, x: Float, y: Float, z: Float) {
        realW = w
        realX = x
        realY = y
        realZ = z
    }

    // Along the sphere of orientations, so the resting one turns at an even pace about one axis
    // and stays a true orientation all the way.
    override fun follow(share: Float) {
        var dot = restW * realW + restX * realX + restY * realY + restZ * realZ
        // A quaternion and its negative are the same orientation; go the short way round.
        val sign = if (dot < 0f) -1f else 1f
        dot *= sign
        val keep: Float
        val take: Float
        if (dot > 0.9995f) {
            keep = 1f - share
            take = share * sign
        } else {
            val whole = acos(dot.coerceAtMost(1f))
            val s = sin(whole)
            keep = sin((1f - share) * whole) / s
            take = sin(share * whole) / s * sign
        }
        val w = restW * keep + realW * take
        val x = restX * keep + realX * take
        val y = restY * keep + realY * take
        val z = restZ * keep + realZ * take
        val length = sqrt(w * w + x * x + y * y + z * z)
        if (length > 0f) {
            restW = w / length
            restX = x / length
            restY = y / length
            restZ = z / length
        }
    }

    override fun land() {
        restW = realW
        restX = realX
        restY = realY
        restZ = realZ
    }

    // The gap is the resting orientation undone, then the real one: the device's own movement,
    // in its own axes. The screen turns the other way about that axis, keeping toward its old
    // place in the room, the same way the gravity follower turns for the same tip.
    override fun measure() {
        var w = restW * realW + restX * realX + restY * realY + restZ * realZ
        var x = restW * realX - restX * realW - restY * realZ + restZ * realY
        var y = restW * realY + restX * realZ - restY * realW - restZ * realX
        var z = restW * realZ - restX * realY + restY * realX - restZ * realW
        if (w < 0f) {
            w = -w
            x = -x
            y = -y
            z = -z
        }
        val sin = sqrt(x * x + y * y + z * z)
        if (!(sin > 1e-6f)) {
            axisX = 0f
            axisY = 0f
            axisZ = 0f
            angle = 0f
            return
        }
        axisX = -x / sin
        axisY = -y / sin
        axisZ = -z / sin
        angle = 2f * atan2(sin, w)
    }

    private companion object {
        /** Quaternions shorter than this carry no orientation worth using. */
        const val MinLength = 0.1f
    }
}
