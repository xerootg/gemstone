package io.github.xerootg.zunelauncher.motion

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
 * Feeds [state] from the device's sensors while it is wanted, and only then. The best sensor
 * present is used: the game rotation vector, the device's whole orientation from accelerometer
 * and gyroscope without the magnetometer, which nearby metal would pull about; then the plain
 * rotation vector, where a gyroscope backs it; then the gravity sensor, which has shake and pushes taken out but cannot see
 * a turn about the vertical; then the accelerometer, smoothed. A device with none stays flat.
 *
 * Readings only say how the device is held. A swing is updated on the display's frame clock,
 * counted as sixty updates a second whatever the display's own rate, from the first reading
 * that moves the device until it is flat again; then nothing runs but the sensor.
 *
 * The activity calls [resume], with the display it is on, [pause] when it leaves the front or
 * the screen goes off, and [stop] once it is no longer seen; settings set [wanted]. The system's
 * "remove animations" counts as not wanted without touching the setting, and
 * [animationsRemoved] says so to settings. Paused, not wanted, or asked to rest by a screen
 * ([PauseTilt]), the sensor stops and a swing in motion settles by itself, as the launcher can
 * still be on show (under a dialog, or as an app opens over it); only [stop] stands the screen
 * flat at once, as nothing is drawn then.
 */
class TiltSensor(context: Context) : SensorEventListener, Choreographer.FrameCallback {
    val state = TiltState()

    private val manager = context.getSystemService(SensorManager::class.java)
    private val resolver = context.contentResolver
    private val displays = context.getSystemService(DisplayManager::class.java)
    // The plain rotation vector is taken only where a gyroscope backs it. Without one it is the
    // accelerometer and the magnetometer alone, whose heading jitters by more than it takes to
    // start a swing, so the gravity sensor reads better there.
    private val sensor = Preferred.firstNotNullOfOrNull { type ->
        manager?.getDefaultSensor(type)?.takeIf { type != Sensor.TYPE_ROTATION_VECTOR || manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null }
    }
    private val follower = when (sensor?.type) {
        Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_ROTATION_VECTOR -> OrientationFollower()
        Sensor.TYPE_ACCELEROMETER -> GravityFollower(raw = true)
        else -> GravityFollower(raw = false)
    }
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

    var animationsRemoved by mutableStateOf(animationsOff())
        private set

    // The system setting can change while the launcher stays in front (a quick-settings tile,
    // split screen), so it is watched while resumed. It is read from the setting itself, as
    // the app's own copy of it may not have caught up yet when this hears of the change.
    private val animationScale = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) {
            animationsRemoved = animationsOff()
            update()
        }
    }

    private fun animationsOff() = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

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
        animationsRemoved = animationsOff()
        update()
    }

    fun pause() {
        resumed = false
        display = null
        resolver.unregisterContentObserver(animationScale)
        displays?.unregisterDisplayListener(turns)
        update()
    }

    /** Nothing of the launcher is on show any more: no swing is left to run unseen. */
    fun stop() {
        if (swinging) frames.removeFrameCallback(this)
        swinging = false
        follower.reset()
        state.set(0f, 0f)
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
    }

    override fun onSensorChanged(event: SensorEvent) {
        val seconds = if (lastReading == 0L) 0f else ((event.timestamp - lastReading) / 1e9f).coerceIn(0f, MaxGap)
        lastReading = event.timestamp
        if (follower.see(event.values, seconds) && !swinging) {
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
        /** Sensors in the order they are preferred, best first. */
        val Preferred = listOf(Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER)

        /**
         * Which way the screen turns against the device. At 1 it turns opposite to the device in
         * the device's own axes, so it keeps toward its old place in the room, seems to lag behind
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
