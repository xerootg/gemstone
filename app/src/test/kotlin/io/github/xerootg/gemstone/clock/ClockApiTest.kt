package io.github.xerootg.gemstone.clock

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.provider.AlarmClock
import android.text.format.DateFormat
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.data.StoredFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.time.ZonedDateTime
import java.util.Calendar
import java.util.Locale

/** How Android and other apps reach the clock: what the manifest lets them ask, and what the clock does with it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = GemApp::class)
class ClockApiTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val app get() = context.applicationContext as GemApp
    private val clock get() = app.clock

    private fun time(minuteOfDay: Int) = AlarmRules.clock(minuteOfDay, DateFormat.is24HourFormat(context), Locale.getDefault())

    private fun asked(intent: Intent): ActivityController<ClockApiActivity> = Robolectric.buildActivity(ClockApiActivity::class.java, intent).create()

    @Test
    fun androidOpensTheClockToShowAlarmsAndTimersAndOnlyAnAllowedAppCanSetOne() {
        val manager = context.packageManager
        fun answering(action: String) = manager.queryIntentActivities(Intent(action).addCategory(Intent.CATEGORY_DEFAULT), 0).map { it.activityInfo.name }.toSet()
        assertEquals(setOf(ClockActivity::class.java.name), answering(AlarmClock.ACTION_SHOW_ALARMS))
        assertEquals(setOf(ClockActivity::class.java.name), answering(AlarmClock.ACTION_SHOW_TIMERS))
        // Showing asks no permission of anyone.
        assertNull(manager.getActivityInfo(ComponentName(context, ClockActivity::class.java), 0).permission)
        // Setting, starting, dismissing and snoozing ask for Android's own permission, so only an app it allows reaches them.
        val api = manager.getActivityInfo(ComponentName(context, ClockApiActivity::class.java), 0)
        assertEquals("com.alarm.permission.SET_ALARM", api.permission)
        for (action in listOf(AlarmClock.ACTION_SET_ALARM, AlarmClock.ACTION_SET_TIMER, AlarmClock.ACTION_DISMISS_ALARM, AlarmClock.ACTION_SNOOZE_ALARM, AlarmClock.ACTION_DISMISS_TIMER)) {
            assertEquals(action, setOf(ClockApiActivity::class.java.name), answering(action))
        }
    }

    @Test
    fun whatRingsIsAServiceThatPlaysSoundWhichNothingOutsideTheAppReaches() {
        val manager = context.packageManager
        val service = manager.getServiceInfo(ComponentName(context, RingService::class.java), PackageManager.GET_META_DATA)
        // Known as a service that plays sound, which is what it does.
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK, service.foregroundServiceType)
        assertFalse(service.exported)
        // What the clock asks Android to send back is the clock's own.
        assertFalse(manager.getReceiverInfo(ComponentName(context, AlarmReceiver::class.java), 0).exported)
        // What the system sends on the phone's restart reaches the other one.
        assertTrue(manager.getReceiverInfo(ComponentName(context, ClockEvents::class.java), 0).exported)
    }

    @Test
    fun anAlarmAskedForWithNoUIIsSetAtOnceAndSaid() {
        ShadowToast.reset()
        asked(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, 7).putExtra(AlarmClock.EXTRA_MINUTES, 30).putExtra(AlarmClock.EXTRA_SKIP_UI, true))
        assertEquals(Alarm("any", 450, asked = true), clock.alarms.value.single().copy(id = "any"))
        assertEquals("alarm set for ${time(450)}", ShadowToast.getTextOfLatestToast())
        // It opened nothing.
        assertNull(clock.takePage())
    }

    @Test
    fun anAlarmAskedForWithItsUIOpensTheClocksFormWithWhatWasAsked() {
        val controller = asked(
            Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, 19)
                .putExtra(AlarmClock.EXTRA_MINUTES, 5)
                .putExtra(AlarmClock.EXTRA_MESSAGE, "pills")
                .putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, arrayListOf(Calendar.MONDAY)),
        )
        assertTrue(clock.alarms.value.isEmpty())
        val page = clock.takePage() as ClockPage.AlarmForm
        assertEquals(Alarm("any", 19 * 60 + 5, setOf(1), name = "pills"), page.start?.copy(id = "any"))
        assertNull(page.id)
        // Said once, so it is not shown twice.
        assertNull(clock.takePage())
        val opened = shadowOf(controller.get()).nextStartedActivity
        assertEquals(ComponentName(context, ClockActivity::class.java), opened.component)
        assertTrue(opened.getBooleanExtra(ClockActivity.PAGE, false))
    }

    @Test
    fun anAlarmAskedForWithNoTimeOpensTheClocksFormAtTheNextHalfHour() {
        asked(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_SKIP_UI, true))
        val page = clock.takePage() as ClockPage.AlarmForm
        // The next half hour from when it was asked: one of those from a moment either side of now.
        val now = ZonedDateTime.now()
        val minute = page.start?.minuteOfDay
        assertTrue("$minute", listOf(AlarmRules.nextHalfHour(now.minusSeconds(5)), AlarmRules.nextHalfHour(now.plusSeconds(5))).contains(minute))
    }

    @Test
    fun withTheSavedAlarmsNotToBeReadAnAskedAlarmOpensTheAlarmsNotTheForm() {
        // The form would save over them, so it is not opened.
        val saved = context.getSharedPreferences(StoredFiles.SETTINGS, Context.MODE_PRIVATE)
        saved.edit().putString(ClockStore.KEY_ALARMS, "{").commit()
        clock.store.reload()
        try {
            assertTrue(clock.store.unreadable.value)
            val controller = asked(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, 7))
            assertNull(clock.takePage())
            val opened = shadowOf(controller.get()).nextStartedActivity
            assertEquals(ComponentName(context, ClockActivity::class.java), opened.component)
            assertEquals(ClockSection.Alarms.ordinal, opened.getIntExtra(ClockActivity.SECTION, -1))
        } finally {
            saved.edit().remove(ClockStore.KEY_ALARMS).commit()
            clock.store.reload()
        }
    }

    @Test
    fun aTimerAskedForWithNoUIIsStartedAndSaid() {
        ShadowToast.reset()
        asked(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, 300).putExtra(AlarmClock.EXTRA_MESSAGE, "tea").putExtra(AlarmClock.EXTRA_SKIP_UI, true))
        assertEquals(300_000L, clock.timer.value.lengthMs)
        assertEquals("tea", clock.timer.value.name)
        assertNotNull(clock.timer.value.endsAt)
        assertEquals("timer set: 5 minutes", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun aTimerAskedForWithItsUIIsLaidOutReadyToStart() {
        val controller = asked(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, 90))
        assertEquals(Timer(90_000L), clock.timer.value)
        val opened = shadowOf(controller.get()).nextStartedActivity
        assertEquals(ComponentName(context, ClockActivity::class.java), opened.component)
        assertEquals(ClockSection.Timer.ordinal, opened.getIntExtra(ClockActivity.SECTION, -1))
    }

    @Test
    fun aTimerAskedForWithItsUILeavesOneRunningAsItIs() {
        // Nothing is confirmed by the owner, so the timer running is not replaced.
        clock.startTimer()
        val running = clock.timer.value
        assertNotNull(running.endsAt)
        asked(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, 90))
        assertEquals(running, clock.timer.value)
        clock.cancelTimer()
        asked(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, 90).putExtra(AlarmClock.EXTRA_MESSAGE, "tea"))
        assertEquals(Timer(90_000L, "tea"), clock.timer.value)
    }

    @Test
    fun aSnoozeOrADismissActsOnTheAlarmRingingAndOtherwiseShowsTheAlarms() {
        // Nothing is ringing: the alarms are shown, where one can be switched off by hand.
        var controller = asked(Intent(AlarmClock.ACTION_SNOOZE_ALARM))
        assertEquals(ClockSection.Alarms.ordinal, shadowOf(controller.get()).nextStartedActivity.getIntExtra(ClockActivity.SECTION, -1))

        // Ringing: dismissed, or snoozed for as long as was asked.
        clock.store.waiting(Waiting("a", System.currentTimeMillis()))
        asked(Intent(AlarmClock.ACTION_DISMISS_ALARM))
        assertNull(clock.waiting.value)

        clock.store.waiting(Waiting("a", System.currentTimeMillis()))
        asked(Intent(AlarmClock.ACTION_SNOOZE_ALARM).putExtra(AlarmClock.EXTRA_ALARM_SNOOZE_DURATION, 15))
        val sleeping = clock.waiting.value
        assertNotNull(sleeping?.againAt)

        // A timer that has rung is dismissed as a timer, not snoozed as an alarm.
        clock.store.waiting(Waiting(null, System.currentTimeMillis()))
        controller = asked(Intent(AlarmClock.ACTION_SNOOZE_ALARM))
        assertNotNull(clock.waiting.value)
        assertEquals(ClockSection.Alarms.ordinal, shadowOf(controller.get()).nextStartedActivity.getIntExtra(ClockActivity.SECTION, -1))
        asked(Intent(AlarmClock.ACTION_DISMISS_TIMER))
        assertNull(clock.waiting.value)
    }
}
