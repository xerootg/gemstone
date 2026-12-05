package io.github.xerootg.zunelauncher.motion

import kotlin.math.pow

/**
 * Turns sensor readings of how the device is held, in its own axes (x to the right edge, y to
 * the top, z out of the screen), into how far the screen turns. Kept free of Android so it can
 * be tested. [GravityFollower] reads which way is up; [OrientationFollower] reads the device's
 * whole orientation, so it also sees a turn about the vertical, which up alone cannot.
 *
 * The screen answers to movement, not to the angle it is held at. A resting pose follows the
 * real one, a tenth of the way each update; the screen turns by [Gain] times the angle between
 * the two, at most [Cap]. So moving the device swings the screen, and holding it still at any
 * angle lets the screen settle flat. Below [Snap] it is exactly flat, the resting pose lands on
 * the real one, and updating stops.
 *
 * The resting pose follows on every reading while the screen is still, too, so a slow drift in
 * the readings, or a turn too small to show, never builds into a gap that a later movement
 * would add to: held still, the gap always closes.
 *
 * Only the turn about axes lying in the screen shows: turning the device like a steering wheel,
 * about the axis through the screen, shows nothing. It still counts as movement, though, so the
 * resting pose keeps following through it and the next tip turns the screen about the right
 * axis. For a movement that mixes the two, the turn is the in-screen part of the whole one, so
 * it shrinks smoothly to nothing as the movement nears pure steering instead of keeping its
 * full size about an axis that swings wildly there.
 */
abstract class TiltFollower {
    /** The screen's turn about the device's x axis (toward its right edge), in radians. */
    var turnX = 0f
        private set

    /** The screen's turn about the device's y axis (toward its top edge), in radians. */
    var turnY = 0f
        private set

    /** Whether a reading has given the pose to rest at since the last [reset]. */
    protected var started = false

    // Whether a swing is being updated; until one is, readings move the resting pose themselves.
    private var live = false

    /**
     * Set by [measure]: the axis, in the device's axes and of unit length, that the screen turns
     * about for the gap between the resting and the real pose, and that gap's angle in radians.
     * The axis is zero when there is no gap, or no way to tell its axis.
     */
    protected var axisX = 0f
    protected var axisY = 0f
    protected var axisZ = 0f
    protected var angle = 0f

    /** Moves the resting pose [share] of the way toward the real one. */
    protected abstract fun follow(share: Float)

    /** Puts the resting pose exactly on the real one. */
    protected abstract fun land()

    /** Works out [axisX], [axisY], [axisZ] and [angle] for the present gap. */
    protected abstract fun measure()

    /**
     * Takes one sensor event's values, [seconds] after the one before, and says whether the gap
     * it opens is wide enough to turn the screen, so a still screen knows to start updating.
     */
    abstract fun see(values: FloatArray, seconds: Float): Boolean

    /** Forgets both poses and stands flat; the next reading is where the device rests. */
    fun reset() {
        started = false
        live = false
        turnX = 0f
        turnY = 0f
    }

    /**
     * Called by a reading before it replaces the real pose: while no swing is live, the resting
     * pose takes the updates since the last reading here, toward the pose that held over them.
     */
    protected fun followWhileStill(seconds: Float) {
        if (!live) follow(share(seconds.coerceAtLeast(0f) * UpdatesPerSecond))
    }

    /** Called once a reading is in: whether a swing starts or goes on. */
    protected fun opens(): Boolean {
        live = live || moving()
        return live
    }

    /**
     * One update, or [updates] of them when frames come at another pace: the resting pose moves
     * toward the real one and the turn follows. Says whether to keep updating; once the gap is
     * under the snap the resting pose jumps onto the real one, so the next movement starts from
     * the same place whichever way it goes.
     */
    fun step(updates: Float = 1f): Boolean {
        follow(share(updates))
        if (!moving()) {
            land()
            live = false
            turnX = 0f
            turnY = 0f
            return false
        }
        // The turn is the axis times the angle, capped as a whole; its part about the axis
        // through the screen is then dropped by keeping only the axis's in-screen components.
        val size = (Gain * angle).coerceAtMost(Cap)
        val x = axisX * size
        val y = axisY * size
        // Steering: still moving, but there is nothing to show.
        val shown = x * x + y * y >= Snap * Snap
        turnX = if (shown) x else 0f
        turnY = if (shown) y else 0f
        live = true
        return true
    }

    /** Whether the whole gap, steering included, is still wide enough to keep updating. */
    private fun moving(): Boolean {
        measure()
        val size = Gain * angle
        return size.isFinite() && size >= Snap
    }

    private fun share(updates: Float): Float = 1f - (1f - Follow).pow(updates.coerceAtLeast(0f))

    companion object {
        /** The share of the way the resting pose moves toward the real one each update. */
        const val Follow = 0.1f

        /** The screen turns this share of the angle between the real and the resting pose. */
        const val Gain = 0.3f

        /** The most the screen turns: 5 degrees, reached at about 16.7 degrees of movement. */
        const val Cap = (5.0 * Math.PI / 180.0).toFloat()

        /** Under this turn, about 0.57 degrees, the screen is flat. */
        const val Snap = 0.01f

        /** Updates a second, the pace the follow share is counted at. */
        const val UpdatesPerSecond = 60f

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
