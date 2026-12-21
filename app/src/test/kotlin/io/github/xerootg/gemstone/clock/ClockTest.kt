package io.github.xerootg.gemstone.clock

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.app.Application
import android.text.format.DateFormat
import io.github.xerootg.gemstone.backup.MapFile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/**
 * The clock's workings against Android's own services: what it asks to be rung, what happens
 * when Android says the time came or the launcher starts, and what another app's request does.
 * What rings is a stand-in here that only counts.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ClockTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val settings = MapFile()
    private val state = MapFile()
    private val rings = ArrayList<String>()
    private var letsRing = true
    private var next = 0
    private val manager: AlarmManager get() = context.getSystemService(AlarmManager::class.java)

    // A Monday afternoon, in whatever zone the phone is in.
    private val zone: ZoneId = ZoneId.systemDefault()
    private val monday = ZonedDateTime.of(2026, 12, 21, 14, 7, 0, 0, zone)

    // The phone's clock, which a test moves: it starts on that Monday afternoon.
    private var at = monday
    private val nowMs = monday.toInstant().toEpochMilli()
    private val ringAt = ZonedDateTime.of(2026, 12, 22, 7, 30, 3, 0, zone)
    private val everyDay = setOf(1, 2, 3, 4, 5, 6, 7)
    private val daily = Alarm("daily", 7 * 60 + 30, everyDay, name = "wake up")
    private val once = Alarm("once", 7 * 60 + 30)

    private fun clock() = Clock(context, ClockStore(settings, state), newId = { "id${next++}" }, ring = { rings += "ring"; letsRing }, timeNow = { at })

    /** The clock's reading of a time on the Tuesday after, in millis. */
    private fun tuesday(hour: Int, minute: Int, second: Int = 0) = ZonedDateTime.of(2026, 12, 22, hour, minute, second, 0, zone).toInstant().toEpochMilli()

    /** When Android is next asked to show its alarm mark: the earliest time set as an alarm clock. */
    private fun nextRung(): Long? = manager.nextAlarmClock?.triggerTime

    private fun notices(): List<String> = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.map {
        it.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
    }

    private fun grantNotices() = shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    private fun time(minuteOfDay: Int) = AlarmRules.clock(minuteOfDay, DateFormat.is24HourFormat(context), Locale.getDefault())

    @Before
    fun androidRingsAtTheVeryMinute() = ShadowAlarmManager.setCanScheduleExactAlarms(true)

    @After
    fun androidRingsAsNearAsItCan() = ShadowAlarmManager.setCanScheduleExactAlarms(false)

    @Test
    fun savingAnAlarmAsksAndroidToRingItAtItsNextMinute() {
        val clock = clock()
        clock.save(daily, monday)
        assertEquals(tuesday(7, 30), nextRung())
        assertEquals(listOf(Planned("daily", tuesday(7, 30))), clock.store.due.value)
        // Asked again, the same time replaces itself: one alarm is set, not two.
        clock.plan(monday)
        assertEquals(1, shadowOf(manager).scheduledAlarms.size)
    }

    @Test
    fun anAlarmSwitchedOffOrTakenOffTheListIsNoLongerRung() {
        val clock = clock()
        clock.save(daily, monday)
        clock.setOn("daily", false, monday)
        assertNull(nextRung())
        assertTrue(clock.store.due.value.isEmpty())
        clock.setOn("daily", true, monday)
        assertEquals(tuesday(7, 30), nextRung())
        clock.remove("daily", monday)
        assertNull(nextRung())
        assertTrue(clock.alarms.value.isEmpty())
    }

    @Test
    fun savingChangesAnAlarmInPlaceAndAddsANewOneAtTheEnd() {
        val clock = clock()
        clock.save(Alarm("a", 450), monday)
        clock.save(Alarm("b", 600), monday)
        clock.save(Alarm("a", 601, name = "changed"), monday)
        assertEquals(listOf(Alarm("a", 601, name = "changed"), Alarm("b", 600)), clock.alarms.value)
        // What cannot be rung is read as what can before it is kept.
        clock.save(Alarm("c", 1500, setOf(0, 9)), monday)
        assertEquals(Alarm("c", AlarmRules.LAST_MINUTE), clock.alarms.value.last())
    }

    @Test
    fun whenAnAlarmFiresItRingsAndItsNextMinuteIsAskedFor() {
        val clock = clock()
        clock.save(daily, monday)
        clock.alarmFired("daily", nextRung()!!, ringAt)
        assertEquals(listOf("ring"), rings)
        assertEquals(Waiting("daily", ringAt.toInstant().toEpochMilli()), clock.waiting.value)
        // One that repeats stays on.
        assertEquals(listOf(daily), clock.alarms.value)
        assertEquals(ZonedDateTime.of(2026, 12, 23, 7, 30, 0, 0, zone).toInstant().toEpochMilli(), nextRung())
        // The same minute coming round again (at the launcher's start) rings nothing more.
        clock.alarmFired("daily", tuesday(7, 30), ringAt.plusSeconds(1))
        assertEquals(listOf("ring"), rings)
    }

    @Test
    fun aOneTimeAlarmOnceRungIsSwitchedOff() {
        val clock = clock()
        clock.save(once, monday)
        clock.save(Alarm("asked", 450, asked = true), monday)
        // Two set for one minute: the one higher on the list is what Android was asked for.
        assertEquals(listOf(Planned("once", tuesday(7, 30)), Planned("asked", tuesday(7, 30))), clock.store.due.value)
        clock.alarmFired("once", nextRung()!!, ringAt)
        assertEquals("once", clock.waiting.value?.alarmId)
        // The other rang with it. Only the first is named while it rings, so one another app asked for goes at once.
        assertEquals(listOf(Alarm("once", 450, on = false)), clock.alarms.value)
    }

    @Test
    fun anAlarmAnotherAppAskedForGoesOnceDismissedMissedOrRungOut() {
        val asked = Alarm("asked", 450, asked = true)
        // Dismissed.
        clock().save(asked, monday)
        val ringing = clock()
        ringing.alarmFired("asked", nextRung()!!, ringAt)
        assertEquals("asked", ringing.waiting.value?.alarmId)
        // Its time and name are still to be shown meanwhile.
        assertEquals(asked.copy(on = false), ringing.alarm("asked"))
        ringing.dismiss()
        assertTrue(clock().alarms.value.isEmpty())
        // Missed while the phone was off.
        clock().save(asked, monday)
        clock().alarmFired("asked", nextRung()!!, ZonedDateTime.of(2026, 12, 22, 9, 30, 0, 0, zone))
        assertTrue(clock().alarms.value.isEmpty())
        // Rung out unheard.
        clock().save(asked, monday)
        val ringingOut = clock()
        ringingOut.alarmFired("asked", nextRung()!!, ringAt)
        ringingOut.timedOut()
        assertTrue(clock().alarms.value.isEmpty())
        // Snoozed, it waits for the snooze to be dismissed too.
        clock().save(asked, monday)
        val snoozed = clock()
        snoozed.alarmFired("asked", nextRung()!!, ringAt)
        snoozed.snooze(10)
        assertNotNull(snoozed.alarm("asked"))
        snoozed.dismiss()
        assertTrue(clock().alarms.value.isEmpty())
    }

    @Test
    fun aMinuteBroughtLateWithinTheHourStillRings() {
        val clock = clock()
        clock.save(once, monday)
        // The phone was asleep and brought it fifty minutes late.
        clock.alarmFired("once", nextRung()!!, ZonedDateTime.of(2026, 12, 22, 8, 20, 0, 0, zone))
        assertEquals(listOf("ring"), rings)
        assertEquals("once", clock.waiting.value?.alarmId)
    }

    @Test
    fun aLateAlarmIsMissedNotRung() {
        grantNotices()
        val clock = clock()
        clock.save(once, monday)
        // Two hours late: the phone was off when it was due.
        clock.alarmFired("once", nextRung()!!, ZonedDateTime.of(2026, 12, 22, 9, 30, 0, 0, zone))
        assertTrue(rings.isEmpty())
        assertNull(clock.waiting.value)
        assertEquals(listOf(once.copy(on = false)), clock.alarms.value)
        assertEquals(listOf("alarm missed"), notices())
    }

    @Test
    fun snoozeSleepsTheAlarmThenItRingsAgain() {
        val clock = clock()
        clock.save(daily, monday)
        clock.alarmFired("daily", nextRung()!!, ringAt)
        // A minute into its ringing.
        val at = ringAt.plusMinutes(1).withSecond(0)
        this.at = at
        clock.snooze(10)
        assertEquals(Waiting("daily", since = at.toInstant().toEpochMilli(), againAt = at.toInstant().toEpochMilli() + 10 * 60_000L), clock.waiting.value)
        assertEquals(at.toInstant().toEpochMilli() + 10 * 60_000L, nextRung())
        this.at = at.plusMinutes(10)
        clock.snoozeFired("daily")
        assertEquals(listOf("ring", "ring"), rings)
        assertEquals(Waiting("daily", since = at.toInstant().toEpochMilli() + 10 * 60_000L), clock.waiting.value)
        // With nothing ringing there is nothing to snooze.
        clock.dismiss()
        clock.snooze(10)
        assertNull(clock.waiting.value)
    }

    @Test
    fun dismissingStopsWhatRingsAndAsksForNothingMore() {
        val clock = clock()
        clock.save(once, monday)
        clock.alarmFired("once", nextRung()!!, ringAt)
        clock.dismiss()
        assertNull(clock.waiting.value)
        assertNull(nextRung())
        assertEquals(listOf(once.copy(on = false)), clock.alarms.value)
    }

    @Test
    fun deletingARingingAlarmStopsIt() {
        val clock = clock()
        clock.save(once, monday)
        clock.alarmFired("once", nextRung()!!, ringAt)
        clock.remove("once", ringAt.plusMinutes(1))
        assertNull(clock.waiting.value)
        assertTrue(clock.alarms.value.isEmpty())
        assertEquals(listOf("ring"), rings)
    }

    @Test
    fun whatRingsItsWholeLengthGoesUnheard() {
        grantNotices()
        val clock = clock()
        clock.save(once, monday)
        clock.alarmFired("once", nextRung()!!, ringAt)
        clock.timedOut()
        assertNull(clock.waiting.value)
        assertEquals(listOf("alarm missed"), notices())
    }

    @Test
    fun whereAndroidWillNotLetItRingTheAlarmIsMissed() {
        grantNotices()
        letsRing = false
        val clock = clock()
        clock.save(once, monday)
        clock.alarmFired("once", nextRung()!!, ringAt)
        // It was asked for all the same.
        assertEquals(listOf("ring"), rings)
        assertNull(clock.waiting.value)
        assertEquals(listOf(once.copy(on = false)), clock.alarms.value)
        assertEquals(listOf("alarm missed"), notices())
    }

    @Test
    fun whereTheServiceItselfIsRefusedTheAlarmIsMissed() {
        // From Android 12 the refusal can come when the service comes to the front, not when it is asked for.
        grantNotices()
        val clock = clock()
        clock.save(once, monday)
        clock.alarmFired("once", nextRung()!!, ringAt)
        clock.couldNotRing(clock.waiting.value)
        assertNull(clock.waiting.value)
        assertEquals(listOf(once.copy(on = false)), clock.alarms.value)
        assertEquals(listOf("alarm missed"), notices())
        // With nothing waiting there is nothing to let go.
        clock.couldNotRing(null)
        assertEquals(listOf("alarm missed"), notices())
    }

    @Test
    fun theTimerIsAskedForAndRingsWhenItRunsOut() {
        val clock = clock()
        clock.startTimer(nowMs = nowMs)
        assertEquals(Timer(5 * 60_000L, endsAt = nowMs + 5 * 60_000L), clock.timer.value)
        assertEquals(nowMs + 5 * 60_000L, nextRung())
        clock.holdTimer(nowMs = nowMs + 60_000L)
        assertEquals(Timer(5 * 60_000L, leftMs = 4 * 60_000L), clock.timer.value)
        assertNull(nextRung())
        // Resumed, it runs the rest.
        clock.startTimer(nowMs = nowMs + 2 * 60_000L)
        assertEquals(nowMs + 6 * 60_000L, nextRung())
        clock.timerFired(nowMs = nowMs + 6 * 60_000L)
        assertEquals(listOf("ring"), rings)
        assertEquals(Timer(5 * 60_000L), clock.timer.value)
        assertEquals(Waiting(null, since = nowMs + 6 * 60_000L), clock.waiting.value)
        assertNull(nextRung())
        // The timer does not snooze.
        clock.snooze(10, nowMs = nowMs + 6 * 60_000L)
        assertEquals(Waiting(null, since = nowMs + 6 * 60_000L), clock.waiting.value)
        clock.dismiss()
        assertNull(clock.waiting.value)
    }

    @Test
    fun aTimerThatRanOutLongAgoIsNotRungAndACancelledOneNever() {
        val clock = clock()
        clock.startTimer(nowMs = nowMs)
        clock.timerFired(nowMs = nowMs + 5 * 60_000L + 2 * 60 * 60_000L)
        assertTrue(rings.isEmpty())
        assertEquals(Timer(5 * 60_000L), clock.timer.value)
        clock.startTimer(nowMs = nowMs)
        clock.cancelTimer()
        assertEquals(Timer(5 * 60_000L), clock.timer.value)
        assertNull(nextRung())
        // Whatever Android was asked for before arrives to nothing running.
        clock.timerFired(nowMs = nowMs + 60_000L)
        assertTrue(rings.isEmpty())
    }

    @Test
    fun aNewTimerReplacesOneThatHasRung() {
        val clock = clock()
        clock.startTimer(nowMs = nowMs)
        clock.timerFired(nowMs = nowMs + 5 * 60_000L)
        assertNotNull(clock.waiting.value)
        clock.startTimer(nowMs = nowMs + 6 * 60_000L)
        assertNull(clock.waiting.value)
        clock.timerFired(nowMs = nowMs + 11 * 60_000L)
        assertNotNull(clock.waiting.value)
        clock.setTimerLength(90_000L, "tea")
        assertNull(clock.waiting.value)
        assertEquals(Timer(90_000L, "tea"), clock.timer.value)
    }

    @Test
    fun afterAStartAndroidIsAskedAgainAndAnAlarmDueSinceIsRungWithinTheHour() {
        clock().save(daily, monday)
        val planned = nextRung()!!
        // A new clock over what is kept, as after a start: asked for the same time again.
        clock().caughtUp(monday)
        assertEquals(planned, nextRung())
        // An alarm due twenty minutes before: rung now.
        clock().caughtUp(ZonedDateTime.of(2026, 12, 22, 7, 50, 0, 0, zone))
        assertEquals(listOf("ring"), rings)
        assertEquals(Waiting("daily", tuesday(7, 50)), clock().waiting.value)
    }

    @Test
    fun caughtUpMissesAnAlarmDueMoreThanAnHourAgo() {
        grantNotices()
        clock().save(once, monday)
        clock().caughtUp(ZonedDateTime.of(2026, 12, 22, 9, 0, 0, 0, zone))
        assertTrue(rings.isEmpty())
        assertEquals(listOf(once.copy(on = false)), clock().alarms.value)
        assertNull(clock().waiting.value)
        assertEquals(listOf("alarm missed"), notices())
    }

    @Test
    fun caughtUpRingsOnWhatWasRingingWhenTheAppStopped() {
        val clock = clock()
        clock.save(once, monday)
        clock.alarmFired("once", nextRung()!!, ringAt)
        rings.clear()
        // Two minutes in, the app stopped under it and starts again: it goes on ringing from where it was.
        clock().caughtUp(ringAt.plusMinutes(2))
        assertEquals(listOf("ring"), rings)
        assertEquals(Waiting("once", ringAt.toInstant().toEpochMilli()), clock().waiting.value)
    }

    @Test
    fun caughtUpEndsATimerThatRanOutWhileTheAppWasAway() {
        clock().startTimer(nowMs = nowMs)
        // Still running: nothing is done to it.
        clock().caughtUp(monday.plusSeconds(30))
        assertEquals(Timer(5 * 60_000L, endsAt = nowMs + 5 * 60_000L), clock().timer.value)
        assertTrue(rings.isEmpty())
        clock().caughtUp(monday.plusSeconds(6 * 60))
        assertEquals(listOf("ring"), rings)
        assertEquals(Timer(5 * 60_000L), clock().timer.value)
        // One that ran out hours ago is over and done with.
        clock().dismiss()
        clock().startTimer(nowMs = nowMs)
        clock().caughtUp(monday.plusHours(4))
        assertEquals(listOf("ring"), rings)
        assertEquals(Timer(5 * 60_000L), clock().timer.value)
    }

    @Test
    fun withoutThePermissionToRingAtTheVeryMinuteItAsksAsNearAsAndroidCan() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        val clock = clock()
        assertFalse(clock.exact())
        clock.save(once, monday)
        val asked = shadowOf(manager).scheduledAlarms.single()
        assertEquals(tuesday(7, 30), asked.triggerAtTime)
        // No alarm clock, which is what Android marks in its status bar.
        assertNull(asked.alarmClockInfo)
        assertTrue(asked.isAllowWhileIdle)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        clock.plan(monday)
        assertNotNull(shadowOf(manager).scheduledAlarms.single().alarmClockInfo)
    }

    @Test
    fun anotherAppsRequestSetsAnAlarmAtOnceWhenItsUIIsSkipped() {
        val clock = clock()
        val asked = clock.setAlarm(AlarmRequest(450, emptySet(), "wake up", null, vibrate = false, skipUi = true), monday)
        assertEquals(Alarm("id0", 450, name = "wake up", vibrate = false, asked = true), asked)
        assertEquals(listOf(asked), clock.alarms.value)
        // One asked for with days to repeat on stays after it has rung.
        val weekly = clock.setAlarm(AlarmRequest(600, setOf(1), "", SILENT, vibrate = true, skipUi = true), monday)
        assertEquals(Alarm("id1", 600, setOf(1), sound = SILENT), weekly)
        // The same again is that alarm, switched on rather than copied.
        clock.setOn("id1", false, monday)
        assertEquals("id1", clock.setAlarm(AlarmRequest(600, setOf(1), "", SILENT, vibrate = true, skipUi = true), monday)?.id)
        assertTrue(clock.alarms.value.single { it.id == "id1" }.on)
        assertEquals(2, clock.alarms.value.size)
        // With its UI to be shown, or with no time, the clock's form is wanted and nothing is saved.
        assertNull(clock.setAlarm(AlarmRequest(480, emptySet(), "", null, vibrate = true, skipUi = false), monday))
        assertNull(clock.setAlarm(AlarmRequest(null, emptySet(), "", null, vibrate = true, skipUi = true), monday))
        assertEquals(2, clock.alarms.value.size)
        // Nor is anything saved over alarms this version cannot read.
        settings.put(ClockStore.KEY_ALARMS, "{")
        assertNull(clock().setAlarm(AlarmRequest(480, emptySet(), "", null, vibrate = true, skipUi = true), monday))
    }

    @Test
    fun anotherAppsTimerIsStartedWhenItsUIIsSkipped() {
        val clock = clock()
        assertTrue(clock.setTimer(TimerRequest(300_000L, "tea", skipUi = true), nowMs = nowMs))
        assertEquals(Timer(300_000L, "tea", endsAt = nowMs + 300_000L), clock.timer.value)
        // With its UI to be shown, or with no length, the clock's page is wanted and nothing is started.
        assertFalse(clock.setTimer(TimerRequest(600_000L, "tea", skipUi = false), nowMs = nowMs))
        assertFalse(clock.setTimer(TimerRequest(null, "tea", skipUi = true), nowMs = nowMs))
        assertEquals(nowMs + 300_000L, clock.timer.value.endsAt)
        // A length past a day runs a day.
        clock.setTimer(TimerRequest(TimerRules.MOST_MS * 2, "", skipUi = true), nowMs = nowMs)
        assertEquals(TimerRules.MOST_MS, clock.timer.value.lengthMs)
    }

    @Test
    fun aDraftIsANewAlarmAtTheNextHalfHour() {
        val clock = clock()
        val draft = clock.draft(monday)
        assertEquals(14 * 60 + 30, draft.minuteOfDay)
        assertTrue(draft.on)
        assertTrue(draft.id != clock.draft(monday).id)
    }

    @Test
    fun anAlarmSleepingAfterASnoozeOutlivesAnotherAlarmThatRingsInFront() {
        val clock = clock()
        clock.save(Alarm("seven", 420), monday)
        clock.save(Alarm("fivePast", 425), monday)
        // Seven o'clock rings, and is slept until eleven minutes past.
        clock.alarmFired("seven", tuesday(7, 0), ZonedDateTime.of(2026, 12, 22, 7, 0, 3, 0, zone))
        val slept = tuesday(7, 1)
        clock.snooze(10, nowMs = slept)
        // Five past rings in front of it. The one asleep goes behind, and keeps its time.
        clock.alarmFired("fivePast", tuesday(7, 5), ZonedDateTime.of(2026, 12, 22, 7, 5, 2, 0, zone))
        assertEquals(Waiting("fivePast", tuesday(7, 5, 2)), clock.waiting.value)
        assertEquals(listOf(Waiting("seven", slept, slept + 10 * 60_000L)), clock.sleeping.value)
        // While something rings in front, nothing is asked for the sleep: it takes its turn as that is let go.
        assertNull(nextRung())
        clock.dismiss(nowMs = tuesday(7, 6))
        assertEquals(Waiting("seven", slept, slept + 10 * 60_000L), clock.waiting.value)
        assertTrue(clock.sleeping.value.isEmpty())
        assertEquals(slept + 10 * 60_000L, nextRung())
        clock.snoozeFired("seven", nowMs = slept + 10 * 60_000L)
        assertEquals(Waiting("seven", slept + 10 * 60_000L), clock.waiting.value)
        assertEquals(listOf("ring", "ring", "ring"), rings)
    }

    @Test
    fun aSleepThatEndedWhileSomethingElseRangIsTakenUpWhenThatIsLetGo() {
        grantNotices()
        val clock = clock()
        clock.save(Alarm("seven", 450), monday)
        clock.alarmFired("seven", tuesday(7, 0), ZonedDateTime.of(2026, 12, 22, 7, 0, 3, 0, zone))
        val againAt = tuesday(7, 0, 30) + 10 * 60_000L
        clock.snooze(10, nowMs = againAt - 10 * 60_000L)
        // The timer runs out a minute after the sleep was to end, and rings in front of it.
        clock.startTimer(nowMs = againAt + 60_000L - 5 * 60_000L)
        clock.timerFired(nowMs = againAt + 60_000L)
        assertEquals(Waiting(null, againAt + 60_000L), clock.waiting.value)
        assertEquals(listOf(Waiting("seven", againAt - 10 * 60_000L, againAt)), clock.sleeping.value)
        // Let go of the timer a minute after the sleep was to end: the alarm rings now, within the hour.
        clock.dismiss(nowMs = againAt + 2 * 60_000L)
        assertEquals(Waiting("seven", againAt + 2 * 60_000L), clock.waiting.value)
        assertTrue(notices().isEmpty())
        clock.dismiss(nowMs = againAt + 3 * 60_000L)
        assertNull(clock.waiting.value)
    }

    @Test
    fun aSleepLetGoMoreThanAnHourAfterItsTimeWasMissed() {
        grantNotices()
        val clock = clock()
        clock.save(Alarm("seven", 450), monday)
        clock.alarmFired("seven", tuesday(7, 0), ZonedDateTime.of(2026, 12, 22, 7, 0, 3, 0, zone))
        val againAt = tuesday(7, 0, 30) + 10 * 60_000L
        clock.snooze(10, nowMs = againAt - 10 * 60_000L)
        clock.startTimer(nowMs = againAt + 60_000L - 5 * 60_000L)
        clock.timerFired(nowMs = againAt + 60_000L)
        // The timer is let go two hours after the alarm was to ring again.
        clock.dismiss(nowMs = againAt + 2 * 60 * 60_000L)
        assertNull(clock.waiting.value)
        assertTrue(clock.sleeping.value.isEmpty())
        assertEquals(listOf("alarm missed"), notices())
    }

    @Test
    fun anAlarmSwitchedOffWhileItSleepsAfterASnoozeDoesNotRingAgain() {
        val clock = clock()
        clock.save(daily, monday)
        clock.alarmFired("daily", nextRung()!!, ringAt)
        clock.snooze(10, nowMs = tuesday(7, 31))
        clock.setOn("daily", false, ringAt)
        assertNull(clock.waiting.value)
        assertTrue(clock.sleeping.value.isEmpty())
        assertNull(nextRung())
    }

    @Test
    fun everyAlarmMissedWhileThePhoneWasOffIsDealtWithNotTheFirstAlone() {
        grantNotices()
        clock().save(Alarm("seven", 450), monday)
        clock().save(Alarm("eight", 480), monday)
        // The phone was off from Monday until Tuesday at five past nine.
        clock().caughtUp(ZonedDateTime.of(2026, 12, 22, 9, 5, 0, 0, zone))
        // Both were due more than an hour before: switched off, and said in one notice.
        assertTrue(rings.toString(), rings.isEmpty())
        assertTrue(clock().alarms.value.all { !it.on })
        assertEquals(listOf("2 alarms missed"), notices())
        val notice = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.single()
        assertEquals("${time(450)}, ${time(480)}", notice.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
    }

    @Test
    fun anAlarmDueWithinTheHourBehindOneRingingWaitsForItsTurn() {
        val clock = clock()
        clock.save(Alarm("seven", 450), monday)
        clock.save(Alarm("eight", 480), monday)
        // Started at nine minutes past eight: seven is thirty-nine minutes late and rings, eight
        // is nine minutes late and waits behind it for its turn.
        clock.caughtUp(ZonedDateTime.of(2026, 12, 22, 8, 9, 0, 0, zone))
        assertEquals(Waiting("seven", tuesday(8, 9)), clock.waiting.value)
        assertEquals(listOf(Waiting("eight", tuesday(8, 0), tuesday(8, 0))), clock.sleeping.value)
        assertEquals(listOf("ring"), rings)
        clock.dismiss(nowMs = tuesday(8, 10))
        assertEquals(Waiting("eight", tuesday(8, 10)), clock.waiting.value)
        assertEquals(listOf("ring", "ring"), rings)
        assertTrue(clock.alarms.value.all { !it.on })
    }

    @Test
    fun alarmsReadAgainAreGivenToAndroid() {
        settings.put(ClockStore.KEY_ALARMS, "{")
        val clock = clock()
        assertTrue(clock.store.unreadable.value)
        // Nothing new is saved over them meanwhile.
        clock.save(Alarm("new", 450), monday)
        assertNull(nextRung())
        assertTrue(clock.alarms.value.isEmpty())
        settings.put(ClockStore.KEY_ALARMS, """[{"id":"a","minuteOfDay":450}]""")
        clock.readAlarmsAgain(monday)
        assertFalse(clock.store.unreadable.value)
        assertEquals(listOf(Alarm("a", 450)), clock.alarms.value)
        assertEquals(tuesday(7, 30), nextRung())
    }

    @Test
    fun aTimerAskedForWithItsUIIsLaidOutOnlyWhileTheTimerIsIdle() {
        val clock = clock()
        clock.startTimer(nowMs = nowMs)
        clock.offerTimerLength(90_000L, "tea")
        assertEquals(Timer(5 * 60_000L, endsAt = nowMs + 5 * 60_000L), clock.timer.value)
        assertEquals(nowMs + 5 * 60_000L, nextRung())
        clock.cancelTimer()
        clock.offerTimerLength(90_000L, "tea")
        assertEquals(Timer(90_000L, "tea"), clock.timer.value)
    }

    @Test
    fun theStopwatchCountsTheTimeThatPasses() {
        val clock = clock()
        clock.startStopwatch()
        ShadowSystemClock.advanceBy(Duration.ofMillis(12_345L))
        assertEquals(12_345L, clock.reading())
        clock.stopStopwatch()
        ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
        assertEquals(12_345L, clock.reading())
    }

    @Test
    fun theStopwatchKeepsWhatItReadsAndItsLaps() {
        val clock = clock()
        clock.startStopwatch()
        assertTrue(clock.stopwatch.value.running)
        clock.lapStopwatch()
        assertEquals(1, clock.stopwatch.value.laps.size)
        clock.stopStopwatch()
        assertFalse(clock.stopwatch.value.running)
        assertEquals(1, clock.stopwatch.value.laps.size)
        assertEquals(0L, clock.reading())
        clock.resetStopwatch()
        assertEquals(Stopwatch(), clock.stopwatch.value)
    }
}
