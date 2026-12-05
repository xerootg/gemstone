package io.github.xerootg.zunelauncher.motion

import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Turns readings of which way is up, in the device's own axes (x to the right edge, y to the
 * top, z out of the screen, as gravity and accelerometer sensors report them), into how far the
 * screen turns. Kept free of Android so it can be tested.
 *
 * The screen answers to movement, not to the angle it is held at. A resting direction follows
 * the real one, a tenth of the way each update; the screen turns by [Gain] times the angle
 * between the two, at most [Cap]. So moving the device swings the screen, and holding it still
 * at any angle lets the screen settle flat. Below [Snap] it is exactly flat and stops updating.
 *
 * Only the direction of up counts, not its strength, and only the turn about axes lying in the
 * screen: turning the device like a steering wheel, about the axis through the screen, shows
 * nothing. It still counts as movement, though, so the resting direction keeps following
 * through it and the next tip turns the screen about the right axis. For a movement that mixes
 * the two, the turn is the in-screen part of the whole one, so it shrinks smoothly to nothing
 * as the movement nears pure steering instead of keeping its full size about an axis that
 * swings wildly there.
 *
 * [raw] says the readings come straight from an accelerometer, with the hand's shake and every
 * push in them; they are smoothed first. A gravity sensor has done that already.
 */
class TiltFollower(private val raw: Boolean) {
    /** The screen's turn about the device's x axis (toward its right edge), in radians. */
    var turnX = 0f
        private set

    /** The screen's turn about the device's y axis (toward its top edge), in radians. */
    var turnY = 0f
        private set

    private var started = false
    private var realX = 0f
    private var realY = 0f
    private var realZ = 0f
    private var restX = 0f
    private var restY = 0f
    private var restZ = 0f

    /** Forgets both directions and stands flat; the next reading is where the device rests. */
    fun reset() {
        started = false
        turnX = 0f
        turnY = 0f
    }

    /**
     * Takes a reading, [seconds] after the one before, and says whether the gap it opens is wide
     * enough to turn the screen, so a still screen knows to start updating.
     */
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
            restX = x
            restY = y
            restZ = z
            return false
        }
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
        return moving()
    }

    /**
     * One update, or [updates] of them when frames come at another pace: the resting direction
     * moves toward the real one and the turn follows. Says whether to keep updating; once the
     * gap is under the snap the resting direction jumps onto the real one, so the next movement
     * starts from the same place whichever way it goes.
     */
    fun step(updates: Float = 1f): Boolean {
        val k = 1f - (1f - Follow).pow(updates.coerceAtLeast(0f))
        restX += (realX - restX) * k
        restY += (realY - restY) * k
        restZ += (realZ - restZ) * k
        val length = sqrt(restX * restX + restY * restY + restZ * restZ)
        if (length > 0f) {
            restX /= length
            restY /= length
            restZ /= length
        }
        if (!moving()) {
            restX = realX
            restY = realY
            restZ = realZ
            turnX = 0f
            turnY = 0f
            return false
        }
        // The turn carrying the resting direction onto the real one is an axis times an angle.
        // It is capped as a whole, and then its part about the axis through the screen is
        // dropped by keeping only the axis's in-screen components.
        val cx = restY * realZ - restZ * realY
        val cy = restZ * realX - restX * realZ
        val cz = restX * realY - restY * realX
        val sin = sqrt(cx * cx + cy * cy + cz * cz)
        val size = Gain * atan2(sin, restX * realX + restY * realY + restZ * realZ)
        val x = cx / sin * size.coerceAtMost(Cap)
        val y = cy / sin * size.coerceAtMost(Cap)
        // Steering, or up turned right over: still moving, but there is nothing to show.
        val shown = sin > 1e-6f && x * x + y * y >= Snap * Snap
        turnX = if (shown) x else 0f
        turnY = if (shown) y else 0f
        return true
    }

    /** Whether the whole gap, steering included, is still wide enough to keep updating. */
    private fun moving(): Boolean {
        val cx = restY * realZ - restZ * realY
        val cy = restZ * realX - restX * realZ
        val cz = restX * realY - restY * realX
        val size = Gain * atan2(sqrt(cx * cx + cy * cy + cz * cz), restX * realX + restY * realY + restZ * realZ)
        return size.isFinite() && size >= Snap
    }

    companion object {
        /** The share of the way the resting direction moves toward the real one each update. */
        const val Follow = 0.1f

        /** The screen turns this share of the angle between the real and the resting direction. */
        const val Gain = 0.3f

        /** The most the screen turns: 5 degrees, reached at about 16.7 degrees of movement. */
        const val Cap = (5.0 * Math.PI / 180.0).toFloat()

        /** Under this turn, about 0.57 degrees, the screen is flat. */
        const val Snap = 0.01f

        /** Seconds of smoothing for raw accelerometer readings, which carry shake and pushes. */
        const val RawSmoothing = 0.15f

        /** Readings shorter than this, in m/s², carry no direction worth using. */
        const val MinUp = 1f

        /**
         * A vector in the device's axes, [dx] toward its right edge and [dy] toward its top, as
         * seen on a screen turned [quarterTurns] times counter-clockwise from the device's own
         * upright: its part toward the screen's right edge.
         */
        fun screenX(dx: Float, dy: Float, quarterTurns: Int): Float = when (quarterTurns and 3) {
            0 -> dx
            1 -> -dy
            2 -> -dx
            else -> dy
        }

        /** The same vector's part toward the screen's top edge. */
        fun screenY(dx: Float, dy: Float, quarterTurns: Int): Float = when (quarterTurns and 3) {
            0 -> dy
            1 -> dx
            2 -> -dy
            else -> -dx
        }
    }
}
