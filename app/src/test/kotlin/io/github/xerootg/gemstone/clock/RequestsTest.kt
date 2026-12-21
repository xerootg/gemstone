package io.github.xerootg.gemstone.clock

import android.app.Application
import android.content.Intent
import android.provider.AlarmClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

/** What another app asked of the clock, read from its intent. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RequestsTest {
    private fun alarm(action: String = AlarmClock.ACTION_SET_ALARM) = Intent(action)

    @Test
    fun anAlarmRequestIsReadFromWhatWasAsked() {
        val intent = alarm()
            .putExtra(AlarmClock.EXTRA_HOUR, 7)
            .putExtra(AlarmClock.EXTRA_MINUTES, 30)
            .putExtra(AlarmClock.EXTRA_MESSAGE, " wake up ")
            .putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, arrayListOf(Calendar.SUNDAY, Calendar.MONDAY, Calendar.FRIDAY))
            .putExtra(AlarmClock.EXTRA_RINGTONE, AlarmClock.VALUE_RINGTONE_SILENT)
            .putExtra(AlarmClock.EXTRA_VIBRATE, false)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        assertEquals(AlarmRequest(7 * 60 + 30, setOf(1, 5, 7), "wake up", SILENT, vibrate = false, skipUi = true), Requests.alarm(intent))
    }

    @Test
    fun withNoTimeAskedTheClocksFormIsWanted() {
        val request = Requests.alarm(alarm())
        assertNull(request.minuteOfDay)
        assertEquals(emptySet<Int>(), request.days)
        assertEquals("", request.name)
        assertNull(request.sound)
        assertEquals(true, request.vibrate)
        assertEquals(false, request.skipUi)
    }

    @Test
    fun aTimeOutsideTheDayIsNoTimeAndMinutesOutsideTheHourAreNone() {
        assertNull(Requests.alarm(alarm().putExtra(AlarmClock.EXTRA_HOUR, 24)).minuteOfDay)
        assertNull(Requests.alarm(alarm().putExtra(AlarmClock.EXTRA_HOUR, -1)).minuteOfDay)
        assertEquals(7 * 60, Requests.alarm(alarm().putExtra(AlarmClock.EXTRA_HOUR, 7).putExtra(AlarmClock.EXTRA_MINUTES, 60)).minuteOfDay)
        assertEquals(7 * 60, Requests.alarm(alarm().putExtra(AlarmClock.EXTRA_HOUR, 7)).minuteOfDay)
    }

    @Test
    fun theSoundIsThePhonesOwnUnlessOneIsNamedOrSilenceIsAsked() {
        assertNull(Requests.alarm(alarm().putExtra(AlarmClock.EXTRA_RINGTONE, "")).sound)
        assertEquals("content://media/external/audio/media/7", Requests.alarm(alarm().putExtra(AlarmClock.EXTRA_RINGTONE, "content://media/external/audio/media/7")).sound)
        assertEquals(SILENT, Requests.alarm(alarm().putExtra(AlarmClock.EXTRA_RINGTONE, AlarmClock.VALUE_RINGTONE_SILENT)).sound)
    }

    @Test
    fun anExtraOfTheWrongShapeIsReadAsNotThere() {
        // The permission these intents ask for is an ordinary one, so any app can send them.
        val days = alarm().putExtra(AlarmClock.EXTRA_DAYS, arrayListOf("monday", "tuesday"))
        assertEquals(emptySet<Int>(), Requests.alarm(days).days)
        val mixed = alarm().putExtra(AlarmClock.EXTRA_DAYS, arrayListOf<Any>(Calendar.MONDAY, "friday", 2.5f, Calendar.FRIDAY))
        assertEquals(setOf(1, 5), Requests.alarm(mixed).days)
    }

    @Test
    fun aLongNameOrAddressIsCut() {
        val long = "x".repeat(5000)
        val request = Requests.alarm(alarm().putExtra(AlarmClock.EXTRA_MESSAGE, long).putExtra(AlarmClock.EXTRA_RINGTONE, "content://media/$long"))
        assertEquals(Asked.MOST_NAME, request.name.length)
        assertEquals(Asked.MOST_ADDRESS, request.sound?.length)
        assertEquals(Asked.MOST_NAME, Requests.timer(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_MESSAGE, long)).name.length)
    }

    @Test
    fun theDaysComeAsTheWeekCountsThemInAListOrAnArray() {
        // Calendar counts the week from sunday, the clock from monday.
        val list = Requests.alarm(alarm().putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, arrayListOf(Calendar.SATURDAY, Calendar.TUESDAY)))
        assertEquals(setOf(6, 2), list.days)
        val array = Requests.alarm(alarm().putExtra(AlarmClock.EXTRA_DAYS, intArrayOf(Calendar.SUNDAY, 13, 0)))
        assertEquals(setOf(7), array.days)
    }

    @Test
    fun aTimerRequestIsReadUpToADay() {
        val request = Requests.timer(
            Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, 300)
                .putExtra(AlarmClock.EXTRA_MESSAGE, " tea ")
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true),
        )
        assertEquals(TimerRequest(300_000L, "tea", skipUi = true), request)
        assertNull(Requests.timer(Intent(AlarmClock.ACTION_SET_TIMER)).lengthMs)
        assertNull(Requests.timer(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, 0)).lengthMs)
        assertNull(Requests.timer(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, 24 * 60 * 60 + 1)).lengthMs)
        assertEquals(24 * 60 * 60 * 1000L, Requests.timer(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, 24 * 60 * 60)).lengthMs)
    }

    @Test
    fun snoozeMinutesAreReadWhereTheyAreAsked() {
        val snooze = { minutes: Int -> Intent(AlarmClock.ACTION_SNOOZE_ALARM).putExtra(AlarmClock.EXTRA_ALARM_SNOOZE_DURATION, minutes) }
        assertEquals(15, Requests.snoozeMinutes(snooze(15)))
        assertNull(Requests.snoozeMinutes(snooze(0)))
        assertNull(Requests.snoozeMinutes(Intent(AlarmClock.ACTION_SNOOZE_ALARM)))
    }
}
