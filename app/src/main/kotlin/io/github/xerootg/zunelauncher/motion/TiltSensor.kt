package io.github.xerootg.zunelauncher.motion

import android.animation.ValueAnimator
import android.content.Context
import android.database.ContentObserver
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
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
 * as sixty updates a second whatever the display's own rate, from the first reading that moves
 * the device until it is flat again; then nothing runs but the sensor.
 *
 * The activity calls [resume], with the display it is on, and [pause] (it pauses when it leaves
 * the front and when the screen goes off); settings set [wanted]. The system's "remove
 * animations" counts as not wanted without touching the setting, and [animationsRemoved] says
 * so to settings. Not wanted, or asked to rest by a screen
 * ([PauseTilt]), the sensor stops and a swing in motion settles by itself; only pausing stands
 * the screen flat at once, as nothing is drawn then.
 */
class TiltSensor(context: Context) : SensorEventListener, Choreographer.FrameCallback {
    val state = TiltState()

    private val manager = context.getSystemService(SensorManager::class.java)
    private val resolver = context.contentResolver
    private val displays = context.getSystemService(DisplayManager::class.java)
    private val gravity = manager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
    private val sensor = gravity ?: manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val follower = TiltFollower(raw = gravity == null)
    private val frames = Choreographer.getInstance()
    private val main = Handler(Looper.getMainLooper())
    private var resumed = false
    private var listening = false
    private var swinging = false
    private var lastReading = 0L
    private var lastFrame = 0L
    private var display: Display? = null

    // How many quarter turns the activity's display is from the device's own upright. Kept up
    // to date as the display turns, including straight from one landscape to the other, which
    // is no configuration change, so the axes are right even in the middle of a swing.
    private var rotation = 0
    private val turns = object : DisplayManager.DisplayListener {
        override fun onDisplayChanged(displayId: Int) {
            val shown = display ?: return
            if (displayId == shown.displayId) rotation = shown.rotation
        }

        override fun onDisplayAdded(displayId: Int) = Unit

        override fun onDisplayRemoved(displayId: Int) = Unit
    }

    var animationsRemoved by mutableStateOf(!ValueAnimator.areAnimatorsEnabled())
        private set

    // The system setting can change while the launcher stays in front (a quick-settings tile,
    // split screen), so it is watched while resumed.
    private val animationScale = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) {
            animationsRemoved = !ValueAnimator.areAnimatorsEnabled()
            update()
        }
    }

    var wanted = false
        set(value) {
            field = value
            update()
        }

    init {
        state.onPausedChange = ::update
    }

    fun resume(display: Display) {
        resumed = true
        this.display = display
        rotation = display.rotation
        displays?.registerDisplayListener(turns, main)
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, animationScale)
        animationsRemoved = !ValueAnimator.areAnimatorsEnabled()
        update()
    }

    fun pause() {
        resumed = false
        resolver.unregisterContentObserver(animationScale)
        displays?.unregisterDisplayListener(turns)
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
                // A sensor the system will not deliver leaves this off, so the next change retries.
                listening = manager?.registerListener(this, sensor, SamplingMicros) == true
            } else {
                manager?.unregisterListener(this)
            }
        }
        // Not drawn while paused, so there is nothing to settle; come back flat.
        if (!resumed) stopSwing()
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
        val x = TiltFollower.screenX(follower.turnX, follower.turnY, rotation)
        val y = TiltFollower.screenY(follower.turnX, follower.turnY, rotation)
        if (x == 0f && y == 0f) {
            // Exactly flat, not a negative zero, so the layers see the same value every time.
            state.set(0f, 0f)
        } else {
            state.set(rotationX = -Lag * Math.toDegrees(x.toDouble()).toFloat(), rotationY = Lag * Math.toDegrees(y.toDouble()).toFloat())
        }
        if (swinging) frames.postFrameCallback(this)
    }

    private companion object {
        /**
         * Which way the screen turns against the device. At 1 it turns the way up turned in the
         * device's own axes, so it keeps toward its old place in the room, seems to lag behind
         * the hand, and then catches up. -1 turns it with the hand instead.
         */
        const val Lag = 1f

        /**
         * Sixty readings a second, one per update, so a steady movement turns the screen evenly
         * instead of stepping on every other update.
         */
        const val SamplingMicros = 16_667

        /** A gap between readings longer than this (the system held them back) counts as this long. */
        const val MaxGap = 0.1f

        /** Swing updates per nanosecond of frame time: sixty a second. */
        const val UpdatesPerNano = 60f / 1e9f

        /** A frame that came very late counts as at most this many updates. */
        const val MaxUpdates = 4f
    }
}
