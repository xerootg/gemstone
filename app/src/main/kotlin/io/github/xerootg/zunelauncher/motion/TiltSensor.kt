package io.github.xerootg.zunelauncher.motion

import android.animation.ValueAnimator
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.view.Choreographer
import android.view.Display
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Feeds [state] from the device's sensors while it is wanted, and only then. The gravity sensor
 * is used where there is one, as it already has shake and pushes taken out; otherwise the
 * accelerometer, smoothed. A device with neither stays flat.
 *
 * Readings only say which way is up. A swing is updated on the display's frame clock, counted
 * as sixty updates a second whatever the display's own rate, from the first reading that turns
 * the screen until it is flat again; then nothing runs but the sensor.
 *
 * The activity calls [resume] and [pause] (it pauses when it leaves the front and when the
 * screen goes off), and settings set [wanted]. The system's "remove animations" counts as not
 * wanted without touching the setting; it is looked at again on every [resume], which is how
 * the owner comes back from changing it, and [animationsRemoved] says so to settings. A screen
 * that asks to pause ([PauseTilt]) stops the sensor and lets a swing in motion settle.
 */
class TiltSensor(context: Context) : SensorEventListener, Choreographer.FrameCallback {
    val state = TiltState()

    private val manager = context.getSystemService(SensorManager::class.java)
    private val displays = context.getSystemService(DisplayManager::class.java)
    private val gravity = manager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
    private val sensor = gravity ?: manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val follower = TiltFollower(raw = gravity == null)
    private val frames = Choreographer.getInstance()
    private var resumed = false
    private var listening = false
    private var swinging = false
    private var lastReading = 0L
    private var lastFrame = 0L
    private var quarterTurns = 0

    var animationsRemoved by mutableStateOf(!ValueAnimator.areAnimatorsEnabled())
        private set

    var wanted = false
        set(value) {
            field = value
            update()
        }

    init {
        state.onPausedChange = ::update
    }

    fun resume() {
        resumed = true
        animationsRemoved = !ValueAnimator.areAnimatorsEnabled()
        update()
    }

    fun pause() {
        resumed = false
        update()
    }

    private fun update() {
        val active = resumed && wanted && sensor != null && !animationsRemoved
        val listen = active && !state.paused
        if (listen != listening) {
            listening = listen
            if (listen) {
                // Unless a swing is still settling, wherever the device is now is where it rests.
                if (!swinging) follower.reset()
                lastReading = 0L
                manager?.registerListener(this, sensor, SamplingMicros)
            } else {
                manager?.unregisterListener(this)
            }
        }
        // Paused by a screen, a swing settles by itself; anything else stands the screen flat.
        if (!active) stopSwing()
    }

    private fun stopSwing() {
        if (swinging) frames.removeFrameCallback(this)
        swinging = false
        follower.reset()
        state.set(0f, 0f)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val seconds = if (lastReading == 0L) 0f else ((event.timestamp - lastReading) / 1e9f).coerceIn(0f, MaxGap)
        lastReading = event.timestamp
        val values = event.values
        if (follower.see(values[0], values[1], values[2], seconds) && !swinging) {
            // The screen may have turned to landscape since the last swing.
            quarterTurns = displays?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: 0
            swinging = true
            lastFrame = 0L
            frames.postFrameCallback(this)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun doFrame(frameTimeNanos: Long) {
        val updates = if (lastFrame == 0L) 1f else ((frameTimeNanos - lastFrame) * UpdatesPerNano).coerceIn(0f, MaxUpdates)
        lastFrame = frameTimeNanos
        swinging = follower.step(updates)
        val x = TiltFollower.screenX(follower.turnX, follower.turnY, quarterTurns)
        val y = TiltFollower.screenY(follower.turnX, follower.turnY, quarterTurns)
        state.set(rotationX = -Lag * Math.toDegrees(x.toDouble()).toFloat(), rotationY = Lag * Math.toDegrees(y.toDouble()).toFloat())
        if (swinging) frames.postFrameCallback(this)
    }

    private companion object {
        /**
         * Which way the screen turns against the device. At 1 it turns the way up turned in the
         * device's own axes, so it keeps toward its old place in the room, seems to lag behind
         * the hand, and then catches up. -1 turns it with the hand instead.
         */
        const val Lag = 1f

        /** Thirty readings a second: enough to follow a hand, light on the battery. */
        const val SamplingMicros = 33_333

        /** A gap between readings longer than this (the system held them back) counts as this long. */
        const val MaxGap = 0.1f

        /** Swing updates per nanosecond of frame time: sixty a second. */
        const val UpdatesPerNano = 60f / 1e9f

        /** A frame that came very late counts as at most this many updates. */
        const val MaxUpdates = 4f
    }
}
