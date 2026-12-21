package io.github.xerootg.gemstone.clock

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import io.github.xerootg.gemstone.GemApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * Rings an alarm or the timer until the owner dismisses it or it has rung its whole length (see
 * [Waiting.limitMs]): its sound on the alarm's own volume, a pulse of vibration where the alarm
 * does, and the phone held awake so it goes on ringing. A notice stands in front meanwhile, with
 * snooze and dismiss on it, that opens the ringing screen over a locked phone.
 *
 * It follows what the clock says is waiting: it goes as soon as nothing rings any more, and
 * started again while something still does (by the system, after the app was stopped under it),
 * it rings on.
 */
class RingService : Service() {
    private val clock get() = (application as GemApp).clock

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var limit: Job? = null
    private var wake: PowerManager.WakeLock? = null
    private var sound: Ringtone? = null
    private var shake: Vibrator? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ClockNotifications.channels(this)
        // What is waiting now is followed as the command arrives; every change after it, here.
        scope.launch { clock.waiting.drop(1).collect { follow(it) } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // In front before anything sounds: Android gives a service a few seconds to show its notice after it is started.
        val waiting = clock.waiting.value
        try {
            place(waiting)
        } catch (e: IllegalStateException) {
            // From Android 12 the refusal comes here, not where the service was asked for: the app was in the
            // background when it started (the launcher was woken for something else under a ringing alarm, say).
            Log.w(Tag, "Android will not let an alarm ring from here (${e.javaClass.simpleName})")
            stopSelf()
            clock.couldNotRing(waiting)
            return START_NOT_STICKY
        }
        follow(waiting)
        // Started again by the system after a stop, it rings on while something is still waiting.
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        hush()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    /** Rings [waiting] from now until its limit, or goes as soon as nothing sounds for it. */
    private fun follow(waiting: Waiting?) {
        limit?.cancel()
        if (waiting == null || !waiting.sounding) {
            stopSelf()
            return
        }
        place(waiting)
        play(waiting)
        limit = scope.launch {
            delay(waiting.limitMs - (System.currentTimeMillis() - waiting.since))
            clock.timedOut()
        }
    }

    private fun place(waiting: Waiting?) {
        val notice = ClockNotifications.ringing(this, clock, waiting)
        // Its kind, as the manifest declares it, goes with the call from Android 10 on, where kinds are.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(ClockNotifications.RINGING_ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(ClockNotifications.RINGING_ID, notice)
        }
    }

    private fun play(waiting: Waiting) {
        hush()
        // The phone is held awake for as long as this may ring and no longer, in case the app stops under it.
        wake = getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gemstone:ringing")?.also { it.acquire(waiting.limitMs + 60_000L) }
        // Whatever else is playing stands back while it rings and comes back after.
        holdOtherAudio(this)
        val alarm = clock.alarm(waiting.alarmId)
        val chosen = alarm?.sound
        val own = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: Settings.System.DEFAULT_ALARM_ALERT_URI
        when {
            chosen == SILENT -> Unit
            chosen == null -> start(own)
            // A ringtone of the owner's own may have gone since it was chosen: the phone's stands in.
            else -> start(chosen.toUri(), standIn = own)
        }
        if (alarm?.vibrate != false) {
            // On the alarm's own attributes, so that it is an alarm vibrating: silent mode and "alarms only" keep it.
            shake = vibrator()?.takeIf { it.hasVibrator() }?.also { it.vibrate(VibrationEffect.createWaveform(Pulse, 0), Sound) }
        }
    }

    private fun start(uri: Uri, standIn: Uri? = null) {
        sound?.stop()
        sound = RingtoneManager.getRingtone(this, uri)?.also {
            it.audioAttributes = Sound
            it.isLooping = true
            it.play()
        }
        if (standIn == null) return
        scope.launch {
            delay(800)
            // Stopped meanwhile (dismissed, snoozed), there is nothing to stand in for.
            val ringing = sound ?: return@launch
            if (!ringing.isPlaying) {
                Log.i(Tag, "the chosen sound does not play: the phone's own alarm sound stands in")
                start(standIn)
            }
        }
    }

    private fun hush() {
        sound?.stop()
        sound = null
        shake?.cancel()
        shake = null
        wake?.let { if (it.isHeld) it.release() }
        wake = null
        letOtherAudioBack(this)
    }

    private fun vibrator(): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)

    companion object {
        private const val Tag = "RingService"

        /** The pulse: half a second on, one off, over and over. */
        private val Pulse = longArrayOf(0, 500, 1000)

        /** The alarm's own stream: its volume, and what a phone set to alarms only still sounds. */
        private val Sound = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        // Asked for by the clock itself only, so a loss told of here needs no answer.
        private val Focus = AudioManager.OnAudioFocusChangeListener { }

        /**
         * Whatever else is playing stands back while it rings and comes back after. From Android 15
         * Android grants this to an app in front, not always to a service that started from the
         * background as what rings does, so it is asked again as the ringing screen comes to the
         * front. Both ask as one client, through the application's own audio manager: asked from
         * each on its own, the screen's request would outlive the screen and never be let go.
         * The older form of the request, as it needs no audio-attribute class of Android's own.
         */
        fun holdOtherAudio(context: Context) {
            val audio = context.applicationContext.getSystemService(AudioManager::class.java) ?: return
            @Suppress("DEPRECATION")
            audio.requestAudioFocus(Focus, AudioManager.STREAM_ALARM, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
        }

        @Suppress("DEPRECATION")
        fun letOtherAudioBack(context: Context) {
            context.applicationContext.getSystemService(AudioManager::class.java)?.abandonAudioFocus(Focus)
        }

        /** Starts what rings. False where Android will not let it start from there (the phone has just started, say). */
        fun ring(context: Context): Boolean = try {
            ContextCompat.startForegroundService(context, Intent(context, RingService::class.java))
            true
        } catch (e: IllegalStateException) {
            Log.w(Tag, "Android will not let an alarm ring from here (${e.javaClass.simpleName})")
            false
        }
    }
}
