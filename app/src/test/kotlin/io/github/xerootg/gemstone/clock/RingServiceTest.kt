package io.github.xerootg.gemstone.clock

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import io.github.xerootg.gemstone.GemApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.ZonedDateTime

/**
 * The service that rings, started for real: it follows what waits, goes as that is let go, and
 * gives up at the length of what it rings.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = GemApp::class)
class RingServiceTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val app get() = context.applicationContext as GemApp
    private var controller: ServiceController<RingService>? = null

    private fun notices(): List<String> = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.map {
        it.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
    }

    @Before
    fun letItShowNotices() = shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    @After
    fun gone() {
        controller?.destroy()
    }

    /** Starts what rings for an alarm waiting now. */
    private fun start(): ServiceController<RingService> = Robolectric.buildService(RingService::class.java, Intent()).create().also { controller = it }.startCommand(0, 1)

    @Test
    fun itStopsWhenWhatRingsIsDismissed() {
        app.clock.save(Alarm("a", 450, name = "wake up"), ZonedDateTime.now())
        app.clock.store.waiting(Waiting("a", System.currentTimeMillis()))
        val service = start()
        assertEquals("a", app.clock.waiting.value?.alarmId)
        assertFalse(shadowOf(service.get()).isStoppedBySelf)
        // Dismissed from the clock: the service goes.
        app.clock.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(app.clock.waiting.value)
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
    }

    @Test
    fun whatRingsItsWholeLengthGoesUnheardAndTheServiceGoes() {
        app.clock.save(Alarm("a", 450, name = "wake up"), ZonedDateTime.now())
        app.clock.store.waiting(Waiting("a", System.currentTimeMillis()))
        val service = start()
        // Not yet its whole length: it rings on.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(9))
        assertEquals("a", app.clock.waiting.value?.alarmId)
        assertFalse(shadowOf(service.get()).isStoppedBySelf)
        // An alarm rings ten minutes at the most.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(2))
        assertNull(app.clock.waiting.value)
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
        // Gone, it takes its notice with it, and only the one that says it was missed is left.
        service.destroy()
        controller = null
        assertEquals(listOf("alarm missed"), notices())
    }

    @Test
    fun whatRingsAndTheRingingScreenAskForOtherAudioAsOneClient() {
        // Android tells clients apart by the audio manager each asks through. A request of the
        // ringing screen's own would outlive the screen: what rings could not let it go, and
        // whatever else was playing would never come back. So each asks through the application's,
        // here an audio manager apart from the ringing screen's own, as on a phone.
        val ofTheApp = AudioManager::class.java.getConstructor(Context::class.java).newInstance(context) as AudioManager
        val application = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getSystemService(name: String): Any? =
                if (name == Context.AUDIO_SERVICE) ofTheApp else super.getSystemService(name)
        }
        val screen = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = application
        }
        assertNull(shadowOf(ofTheApp).lastAudioFocusRequest)
        RingService.holdOtherAudio(screen)
        assertNotNull(shadowOf(ofTheApp).lastAudioFocusRequest)
        RingService.letOtherAudioBack(screen)
        assertNotNull(shadowOf(ofTheApp).lastAbandonedAudioFocusListener)
    }

    @Test
    fun theRingingScreenHoldsOtherAudioOnlyWhileSomethingRings() {
        val audio = shadowOf(context.getSystemService(AudioManager::class.java))
        // Brought back for a moment as another screen closes over a ring that ended: nothing is to be held,
        // and a request made then would never be let go.
        val ended = Robolectric.buildActivity(RingActivity::class.java).setup()
        assertNull(audio.lastAudioFocusRequest)
        ended.pause().stop().destroy()
        // Ringing: in front, it asks, as Android grants the request to an app in front alone from Android 15.
        app.clock.save(Alarm("a", 450, name = "wake up"), ZonedDateTime.now())
        app.clock.store.waiting(Waiting("a", System.currentTimeMillis()))
        val ringing = Robolectric.buildActivity(RingActivity::class.java).setup()
        try {
            assertNotNull(audio.lastAudioFocusRequest)
        } finally {
            ringing.pause().stop().destroy()
        }
    }

    @Test
    fun startedWithNothingWaitingItGoesAtOnce() {
        val service = start()
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
    }

    @Test
    fun snoozedItStopsUntilTheAlarmRingsAgain() {
        app.clock.save(Alarm("a", 450, name = "wake up"), ZonedDateTime.now())
        app.clock.store.waiting(Waiting("a", System.currentTimeMillis()))
        val service = start()
        app.clock.snooze(10)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(app.clock.waiting.value?.sounding == true)
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
    }
}
