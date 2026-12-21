package io.github.xerootg.gemstone.clock

import android.app.AlarmManager
import android.app.AlarmManager.AlarmClockInfo
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import android.util.Log
import androidx.core.net.toUri
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import java.util.UUID

/** What the clock asks Android to send back when a time comes, and what its notice's buttons send, to [AlarmReceiver]. */
internal object Fired {
    /** An alarm on the list is due: [ID] names it and [WHEN] is the minute it was due, by the phone's clock. */
    const val ALARM = "io.github.xerootg.gemstone.clock.ALARM"

    /** An alarm sleeping after a snooze is to ring again. */
    const val SNOOZE = "io.github.xerootg.gemstone.clock.SNOOZE"

    /** The timer has run out. */
    const val TIMER = "io.github.xerootg.gemstone.clock.TIMER"

    const val ID = "id"
    const val WHEN = "when"

    /** From the notice and the clock's own buttons: sleep the alarm ringing for [MINUTES], or stop what rings. */
    const val SLEEP = "io.github.xerootg.gemstone.clock.SLEEP"
    const val WAKE = "io.github.xerootg.gemstone.clock.WAKE"
    const val MINUTES = "minutes"
}

/** The clock's sections, in the order its twist shows them. */
enum class ClockSection { Alarms, Timer, Stopwatch }

/**
 * The clock's workings, shared by its pages, by what Android starts when an alarm or the timer
 * is due, and by what rings: the alarms, the timer and the stopwatch as [store] keeps them, what
 * is waiting for the owner, and the times Android is asked to ring. Changed on the main thread,
 * as the pages and Android's own calls are.
 */
class Clock(
    private val context: Context,
    val store: ClockStore,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    /** Starts what rings, and says whether Android let it start from where it was called. */
    private val ring: () -> Boolean = { RingService.ring(context) },
    /** The time now, by the phone's clock; every method takes it in, and reads it from here unless given. */
    private val timeNow: () -> ZonedDateTime = { ZonedDateTime.now() },
) {
    val alarms: StateFlow<List<Alarm>> get() = store.alarms
    val timer: StateFlow<Timer> get() = store.timer
    val stopwatch: StateFlow<Stopwatch> get() = store.stopwatch

    /** What has rung and waits for the owner, or null while nothing does. */
    val waiting: StateFlow<Waiting?> get() = store.waiting

    fun alarm(id: String?): Alarm? = id?.let { wanted -> store.alarms.value.firstOrNull { it.id == wanted } }

    /** The page the clock is to open on, kept a moment for it by [ClockApiActivity] just before it starts the clock; see [takePage]. */
    internal var held: ClockPage? = null

    /** The page kept for the clock, and cleared, so that it is shown once. */
    fun takePage(): ClockPage? = held.also { held = null }

    /** An alarm not saved yet, for the clock's form to start from: at the next half hour. */
    fun draft(now: ZonedDateTime = timeNow()): Alarm = Alarm(newId(), AlarmRules.nextHalfHour(now))

    /** Whether Android rings the clock at the very minute: before Android 12 always, then while its exact-alarm permission stands. */
    fun exact(): Boolean = manager()?.let(::exact) ?: false

    /** A time by the phone's clock, as minutes after midnight in [zone]. */
    fun minuteOfDay(at: Long, zone: ZoneId = ZoneId.systemDefault()): Int = Instant.ofEpochMilli(at).atZone(zone).let { it.hour * 60 + it.minute }

    // The alarms.

    /** Saves [alarm]: one already on the list in its place, a new one at the end. Then Android is asked what to ring next. */
    fun save(alarm: Alarm, now: ZonedDateTime = timeNow()) {
        val saved = alarm.tidy()
        val before = store.alarms.value
        store.keep(if (before.any { it.id == saved.id }) before.map { if (it.id == saved.id) saved else it } else before + saved)
        plan(now)
    }

    /** Takes the alarm [id] off the list; ringing, it is stopped first. */
    fun remove(id: String, now: ZonedDateTime = timeNow()) {
        if (store.waiting.value?.alarmId == id) store.waiting(null)
        store.keep(store.alarms.value.filterNot { it.id == id })
        plan(now)
    }

    /** Switches the alarm [id] on or off. One switched off while it rings is left to be dismissed. */
    fun setOn(id: String, on: Boolean, now: ZonedDateTime = timeNow()) {
        store.keep(store.alarms.value.map { if (it.id == id) it.copy(on = on) else it })
        plan(now)
    }

    /**
     * Asks Android to ring what is due next after [now]: the first alarm, the timer's end, and
     * an alarm sleeping after a snooze. Each replaces what was asked for before it, so nothing
     * rings twice; a time that is no longer due is taken back. Where Android will not ring at the
     * very minute (see [exact]) it rings as near as it can bring it.
     */
    fun plan(now: ZonedDateTime = timeNow()) {
        val manager = manager() ?: return
        val due = AlarmRules.next(store.alarms.value, now)
        val dueAt = due?.at?.toInstant()?.toEpochMilli()
        ask(manager, Fired.ALARM, ClockSection.Alarms, dueAt) {
            it.putExtra(Fired.ID, due?.alarm?.id).putExtra(Fired.WHEN, dueAt ?: 0L)
        }
        ask(manager, Fired.TIMER, ClockSection.Timer, store.timer.value.endsAt)
        ask(manager, Fired.SNOOZE, ClockSection.Alarms, store.waiting.value?.againAt)
        store.due(if (due != null && dueAt != null) Planned(due.alarm.id, dueAt) else null)
    }

    private fun ask(manager: AlarmManager, which: String, section: ClockSection, at: Long?, fill: (Intent) -> Unit = {}) {
        // One place for each kind of time, so what was asked for before is replaced and never rings twice.
        val fire = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, AlarmReceiver::class.java).setAction(which).setData("gemstone://clock/ring/$which".toUri()).also(fill),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (at == null) {
            manager.cancel(fire)
            return
        }
        try {
            if (exact(manager)) manager.setAlarmClock(AlarmClockInfo(at, ClockActivity.opening(context, section)), fire)
            else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, fire)
        } catch (e: SecurityException) {
            // The permission went between reading it and asking.
            Log.w(Tag, "alarms will ring as near as Android can bring them")
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, fire)
        }
    }

    // What Android sends back.

    /** The alarm [id] is due, asked for at [plannedAt]. Brought within the hour it rings now; later than that it was missed. */
    fun alarmFired(id: String, plannedAt: Long, now: ZonedDateTime = timeNow()) {
        val alarm = store.alarms.value.firstOrNull { it.id == id && it.on }
        // Switched off since it was asked for, or (at the launcher's start) already ringing from this very minute.
        if (alarm == null || store.waiting.value?.let { it.alarmId == id && it.sounding } == true) return plan(now)
        val at = Instant.ofEpochMilli(plannedAt).atZone(now.zone)
        val rung = AlarmRules.together(alarm, at, store.alarms.value)
        if (now.toInstant().toEpochMilli() - plannedAt > AlarmRules.LATE_MS) missed(rung) else rings(Waiting(alarm.id, now.toInstant().toEpochMilli()), rung, now)
    }

    /** An alarm sleeping after a snooze is to ring again. */
    fun snoozeFired(nowMs: Long = nowMs()) {
        val waiting = store.waiting.value
        if (waiting == null) return plan()
        val againAt = waiting.againAt ?: return
        store.waiting(null)
        // The phone was off through the rest of its sleep: ringing now would be an hour or more late.
        if (nowMs - againAt > AlarmRules.LATE_MS) return unheard(waiting)
        rings(waiting.copy(since = nowMs, againAt = null), emptyList(), Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()))
    }

    /** The timer has run out. One that did while the phone was off is over and done with, not worth ringing now. */
    fun timerFired(nowMs: Long = nowMs()) {
        val timer = store.timer.value
        val endsAt = timer.endsAt ?: return
        store.keep(TimerRules.cancel(timer))
        if (nowMs - endsAt > AlarmRules.LATE_MS) plan() else rings(Waiting(null, nowMs), emptyList(), Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()))
    }

    /** The alarm ringing sleeps for [minutes], then rings again. The timer does not. */
    fun snooze(minutes: Int = AlarmRules.SNOOZE_MINUTES, nowMs: Long = nowMs()) {
        val waiting = store.waiting.value ?: return
        if (waiting.alarmId == null || !waiting.sounding) return
        store.waiting(waiting.copy(since = nowMs, againAt = nowMs + minutes.coerceAtLeast(1) * 60_000L))
        plan()
    }

    /** Stops what rings, and lets nothing ring again for it. */
    fun dismiss() {
        val waiting = store.waiting.value ?: return
        store.waiting(null)
        retire(waiting.alarmId)
        plan()
    }

    /** It rang its whole length and went unheard. */
    fun timedOut() {
        val waiting = store.waiting.value ?: return
        unheard(waiting)
    }

    /** What was waiting could not be brought to the front to ring (see [RingService]): it counts as gone unheard. */
    fun couldNotRing(waiting: Waiting?) {
        if (waiting != null) unheard(waiting)
    }

    /**
     * Called when the launcher starts and when the phone does, as neither keeps what Android was
     * asked to ring: an alarm due since is rung if it is still within the hour and missed if
     * not, a timer that ran out rings, what was ringing when the app stopped rings again while
     * its length lasts, and Android is asked afresh what to ring next.
     */
    fun caughtUp(now: ZonedDateTime = timeNow()) {
        val nowMs = now.toInstant().toEpochMilli()
        // Read before anything is dealt with below, each of which may start something waiting.
        val waiting = store.waiting.value
        val planned = store.due.value
        if (planned != null && nowMs >= planned.at) {
            store.alarms.value.firstOrNull { it.id == planned.alarmId && it.on }?.let { alarmFired(it.id, planned.at, now) }
        }
        val endsAt = store.timer.value.endsAt
        if (endsAt != null && endsAt <= nowMs) timerFired(nowMs)
        val againAt = waiting?.againAt
        when {
            waiting == null -> Unit
            againAt == null && nowMs - waiting.since < waiting.limitMs -> if (!ring()) unheard(waiting)
            againAt == null -> unheard(waiting)
            nowMs >= againAt -> snoozeFired(nowMs)
            // A sleep still ahead of now is asked for again with the rest.
            else -> Unit
        }
        plan(now)
    }

    /** [waiting] rings from [now]: [rung] are done with as having rung, and Android is asked what comes next. */
    private fun rings(waiting: Waiting, rung: List<Alarm>, now: ZonedDateTime) {
        doneRinging(rung, waiting.alarmId)
        store.waiting(waiting)
        plan(now)
        // Ringing needs Android to let the service start; where it will not (the phone has just started, say) the alarm is missed.
        if (!ring()) unheard(waiting)
    }

    /** Alarms [rung] whose minute passed while the phone was off: done with as having rung, and said to be missed. */
    private fun missed(rung: List<Alarm>) {
        doneRinging(rung, rung.first().id)
        unheard(rung.first().id)
    }

    /**
     * [alarms] are done with as having rung. Only the one with [shown] is named while it waits
     * for the owner, so one another app asked for among the rest goes from the list at once.
     */
    private fun doneRinging(alarms: List<Alarm>, shown: String?) {
        if (alarms.isEmpty()) return
        store.keep(AlarmRules.afterRinging(store.alarms.value, alarms).filterNot { it.asked && it.id != shown })
    }

    /** Nothing rings for [waiting] any more: it is let go, and the owner is told it went unheard. */
    private fun unheard(waiting: Waiting) = unheard(waiting.alarmId)

    private fun unheard(alarmId: String?) {
        // Named while it is still on the list: an alarm asked for goes from it below.
        val words = RingWords.missed(alarmId, alarm(alarmId), store.timer.value.name, is24(), Locale.getDefault())
        store.waiting(null)
        retire(alarmId)
        plan()
        ClockNotifications.missed(context, words, if (alarmId == null) ClockSection.Timer else ClockSection.Alarms)
    }

    /**
     * An alarm another app asked for goes from the list once it has rung and nothing waits for it
     * any more (see [Alarm.asked]); one still waiting to be dismissed stays, to be shown.
     */
    private fun retire(alarmId: String?) {
        val gone = alarm(alarmId)?.takeIf { it.asked } ?: return
        store.keep(store.alarms.value.filterNot { it.id == gone.id })
    }

    // Another app's requests.

    /**
     * Another app's SET_ALARM. With a time and its own UI to be skipped, the alarm is switched on
     * or added at once and returned; anything else is for the clock's form, and there is none to
     * return. An alarm already on the list set just so is switched on rather than copied.
     */
    fun setAlarm(request: AlarmRequest, now: ZonedDateTime = timeNow()): Alarm? {
        val minute = request.minuteOfDay ?: return null
        if (!request.skipUi || store.unreadable.value) return null
        val same = store.alarms.value.firstOrNull { it.minuteOfDay == minute && it.days == request.days && it.name == request.name && it.sound == request.sound }
        if (same != null) {
            if (!same.on) setOn(same.id, true, now)
            return same
        }
        // One asked for with no day to repeat on is to go once it has rung.
        val alarm = Alarm(newId(), minute, request.days, on = true, name = request.name, sound = request.sound, vibrate = request.vibrate, asked = request.days.isEmpty())
        save(alarm, now)
        return alarm
    }

    /** Another app's SET_TIMER with a length and its own UI to be skipped: the timer starts. Says whether it did. */
    fun setTimer(request: TimerRequest, nowMs: Long = nowMs()): Boolean {
        val length = request.lengthMs ?: return false
        if (!request.skipUi) return false
        startTimer(TimerRules.ofLength(length, request.name), nowMs)
        return true
    }

    // The timer.

    /** Runs the timer from where it stands: the whole length, or the rest it was held with. */
    fun startTimer(nowMs: Long = nowMs()) = startTimer(store.timer.value, nowMs)

    private fun startTimer(timer: Timer, nowMs: Long) {
        silenceTimer()
        store.keep(TimerRules.start(timer, nowMs))
        plan()
    }

    /** Holds the timer where it stands. */
    fun holdTimer(nowMs: Long = nowMs()) {
        store.keep(TimerRules.hold(store.timer.value, nowMs))
        plan()
    }

    /** Stops the timer; its length stays for the next run. */
    fun cancelTimer() {
        store.keep(TimerRules.cancel(store.timer.value))
        plan()
    }

    /** The timer idle and [lengthMs] long, with any earlier one forgotten. */
    fun setTimerLength(lengthMs: Long, name: String = "") {
        silenceTimer()
        store.keep(TimerRules.ofLength(lengthMs, name))
        plan()
    }

    // A new timer replaces one that has rung and is still waiting.
    private fun silenceTimer() {
        val waiting = store.waiting.value
        if (waiting != null && waiting.alarmId == null) dismiss()
    }

    // The stopwatch.

    fun startStopwatch() = store.keep(StopwatchRules.start(store.stopwatch.value, moment()))

    fun stopStopwatch() = store.keep(StopwatchRules.stop(store.stopwatch.value, moment()))

    fun resetStopwatch() = store.keep(StopwatchRules.reset())

    fun lapStopwatch() = store.keep(StopwatchRules.lap(store.stopwatch.value, moment()))

    /** Where the stopwatch stands now, in millis. It goes on counting while the app is away. */
    fun reading(): Long = StopwatchRules.reading(store.stopwatch.value, moment())

    private fun moment() = Now(SystemClock.elapsedRealtime(), System.currentTimeMillis(), boot())

    private fun nowMs(): Long = timeNow().toInstant().toEpochMilli()

    // Which start-up of the phone this is: the uptime starts again at each.
    private fun boot(): Int = try {
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT)
    } catch (e: Settings.SettingNotFoundException) {
        0
    }

    private fun is24(): Boolean = DateFormat.is24HourFormat(context)

    private fun manager(): AlarmManager? = context.getSystemService(AlarmManager::class.java)

    private fun exact(manager: AlarmManager): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()

    private companion object {
        const val Tag = "Clock"
    }
}
