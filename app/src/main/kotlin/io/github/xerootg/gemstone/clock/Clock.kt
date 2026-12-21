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

    /** An alarm sleeping after a snooze is to ring again: [ID] names it. */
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

    /** What has rung and waits for the owner now, or null while nothing does. */
    val waiting: StateFlow<Waiting?> get() = store.waiting

    /** Alarms sleeping after a snooze behind what waits now, each until its time to ring again. */
    val sleeping: StateFlow<List<Waiting>> get() = store.sleepers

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

    /**
     * Saves [alarm]: one already on the list in its place, a new one at the end. Then Android is
     * asked what to ring next. Nothing is saved over alarms this version cannot read (see
     * [ClockStore.unreadable]): until they are read again or dropped, none can be on the list.
     */
    fun save(alarm: Alarm, now: ZonedDateTime = timeNow()) {
        val saved = alarm.tidy()
        val before = store.alarms.value
        val known = before.any { it.id == saved.id }
        if (store.unreadable.value && !known) return
        store.keep(if (known) before.map { if (it.id == saved.id) saved else it } else before + saved)
        plan(now)
    }

    /** Takes the alarm [id] off the list; ringing, or sleeping after a snooze, it is let go first. */
    fun remove(id: String, now: ZonedDateTime = timeNow()) {
        store.sleepers(store.sleepers.value.filterNot { it.alarmId == id })
        if (store.waiting.value?.alarmId == id) {
            store.waiting(null)
            next()
        }
        store.keep(store.alarms.value.filterNot { it.id == id })
        plan(now)
    }

    /** Switches the alarm [id] on or off. One switched off while it sleeps after a snooze does not ring again; one ringing is left to be dismissed. */
    fun setOn(id: String, on: Boolean, now: ZonedDateTime = timeNow()) {
        store.keep(store.alarms.value.map { if (it.id == id) it.copy(on = on) else it })
        if (!on) wake(id)
        plan(now)
    }

    /** The saved alarms read again, as they are saved now, and Android asked what to ring from what they say. */
    fun readAlarmsAgain(now: ZonedDateTime = timeNow()) {
        store.reload()
        plan(now)
    }

    /** A new, empty list of alarms in place of one this version cannot read; Android is asked what to ring from it. */
    fun startAlarmsOver(now: ZonedDateTime = timeNow()) {
        store.keep(emptyList())
        plan(now)
    }

    /**
     * Asks Android to ring what is due next after [now]: the first alarm, the timer's end, and
     * the alarm sleeping after a snooze that rings again first. Each replaces what was asked for
     * before it, so nothing rings twice; a time that is no longer due is taken back. Where
     * Android will not ring at the very minute (see [exact]) it rings as near as it can bring
     * it. When every alarm is next due is kept too, so that a start can tell what was missed.
     */
    fun plan(now: ZonedDateTime = timeNow()) {
        val manager = manager() ?: return
        val due = AlarmRules.next(store.alarms.value, now)
        val dueAt = due?.at?.toInstant()?.toEpochMilli()
        ask(manager, Fired.ALARM, ClockSection.Alarms, dueAt) {
            it.putExtra(Fired.ID, due?.alarm?.id).putExtra(Fired.WHEN, dueAt ?: 0L)
        }
        ask(manager, Fired.TIMER, ClockSection.Timer, store.timer.value.endsAt)
        val sleep = nextSleep()
        ask(manager, Fired.SNOOZE, ClockSection.Alarms, sleep?.second) { it.putExtra(Fired.ID, sleep?.first?.alarmId) }
        store.due(AlarmRules.planned(store.alarms.value, now))
    }

    /**
     * The sleep Android is asked to bring back, and when: the first due among the one sleeping
     * in front and those sleeping behind. While something rings in front, nothing is asked: those
     * behind take their turn as it is let go.
     */
    private fun nextSleep(): Pair<Waiting, Long>? {
        val head = store.waiting.value
        if (head != null && head.sounding) return null
        return (listOfNotNull(head) + store.sleepers.value)
            .mapNotNull { waiting -> waiting.againAt?.let { waiting to it } }
            .minByOrNull { it.second }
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

    /**
     * The alarm [id], sleeping after a snooze, is to ring again. It rings now, taking the place
     * of whatever waited in front; brought more than an hour past its time (the phone was off
     * through the rest of its sleep) it was missed instead. Without an [id], the one sleeping
     * that rings again first is meant.
     */
    fun snoozeFired(id: String?, nowMs: Long = nowMs()) {
        val sleeping = (listOfNotNull(store.waiting.value) + store.sleepers.value).mapNotNull { waiting ->
            if (waiting.alarmId != null) waiting.againAt?.let { waiting to it } else null
        }
        val sleeper = (sleeping.firstOrNull { it.first.alarmId == id } ?: sleeping.minByOrNull { it.second })?.first ?: return plan()
        val againAt = sleeper.againAt ?: return plan()
        if (store.waiting.value == sleeper) store.waiting(null) else store.sleepers(store.sleepers.value.filterNot { it.alarmId == sleeper.alarmId })
        if (nowMs - againAt > AlarmRules.LATE_MS) return unheard(sleeper)
        rings(sleeper.copy(since = nowMs, againAt = null), emptyList(), Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()))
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

    /** Stops what waits in front, and lets nothing ring again for it. An alarm sleeping behind takes its turn, from [nowMs]. */
    fun dismiss(nowMs: Long = nowMs()) {
        val waiting = store.waiting.value ?: return
        store.waiting(null)
        retire(waiting.alarmId)
        next(nowMs)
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
     * asked to ring: an alarm due since rings if it is still within the hour and is missed if
     * not, and so for every alarm due since, not the first alone; a timer that ran out rings; a
     * sleep that ended rings again; what was ringing when the app stopped rings again while its
     * length lasts; and Android is asked afresh what to ring next.
     */
    fun caughtUp(now: ZonedDateTime = timeNow()) {
        val nowMs = now.toInstant().toEpochMilli()
        // Read before anything is dealt with below, as each step may start something else waiting.
        val wasWaiting = store.waiting.value
        val wasSleeping = store.sleepers.value

        // Everything due since the app last asked Android, in the order it was due: sleeps that
        // ended and alarms. The first rings; one due within the hour with it waits behind, to
        // ring as soon as that is let go; one due more than an hour ago was missed.
        val ended = (wasSleeping + listOfNotNull(wasWaiting)).mapNotNull { waiting -> waiting.againAt?.let { it to waiting } }
        val dueAlarms = store.due.value.filter { nowMs >= it.at }.sortedBy { it.at }.mapNotNull { planned ->
            store.alarms.value.firstOrNull { it.id == planned.alarmId && it.on }?.let { planned.at to it }
        }
        val overdue = ArrayList<Alarm>()
        val behind = ArrayList<Pair<Alarm, Long>>()
        for ((at, due) in (ended + dueAlarms).sortedBy { it.first }) {
            if (due is Waiting) {
                // A sleep that ended while the app was away rings again now, within the hour of
                // its time. While something else already rings, it sleeps on behind, and takes
                // its turn as that is let go.
                if (store.waiting.value?.sounding != true) snoozeFired(due.alarmId, nowMs)
            } else {
                val alarm = due as Alarm
                when {
                    nowMs - at > AlarmRules.LATE_MS -> overdue += alarm
                    store.waiting.value?.sounding == true -> behind += alarm to at
                    else -> alarmFired(alarm.id, at, now)
                }
            }
        }
        val endsAt = store.timer.value.endsAt
        if (endsAt != null && endsAt <= nowMs) timerFired(nowMs)
        if (behind.isNotEmpty()) {
            // Done with as having rung, but kept on the list to be named when they ring.
            store.keep(AlarmRules.afterRinging(store.alarms.value, behind.map { it.first }))
            store.sleepers(store.sleepers.value + behind.map { (alarm, at) -> Waiting(alarm.id, at, at) })
        }
        if (overdue.isNotEmpty()) missed(overdue)

        // What was ringing when the app stopped goes on ringing while its length lasts; past that, it went unheard.
        val stillWaiting = store.waiting.value
        if (stillWaiting != null && stillWaiting == wasWaiting) {
            if (nowMs - stillWaiting.since < stillWaiting.limitMs) {
                if (!ring()) unheard(stillWaiting)
            } else {
                unheard(stillWaiting)
            }
        }
        plan(now)
    }

    /**
     * [waiting] rings from [now]: [rung] are done with as having rung, and Android is asked what
     * comes next. An alarm sleeping after a snooze that this one overtakes is not lost: it
     * waits behind, for when this one is let go.
     */
    private fun rings(waiting: Waiting, rung: List<Alarm>, now: ZonedDateTime) {
        val before = store.waiting.value
        if (before != null && before.alarmId != null && before.againAt != null && before.alarmId != waiting.alarmId) {
            store.sleepers(store.sleepers.value.filterNot { it.alarmId == before.alarmId } + before)
        }
        doneRinging(rung, waiting.alarmId)
        store.waiting(waiting)
        plan(now)
        // Ringing needs Android to let the service start; where it will not (the phone has just started, say) the alarm is missed.
        if (!ring()) unheard(waiting)
    }

    /**
     * What waited in front has been let go. The alarm sleeping behind it, if any, takes its
     * turn: ringing now if its time came within the hour, missed past that, or asleep until its
     * time if that is still ahead.
     */
    private fun next(nowMs: Long = nowMs()) {
        val first = store.sleepers.value.firstOrNull() ?: return plan()
        store.sleepers(store.sleepers.value.drop(1))
        val againAt = first.againAt ?: return plan()
        when {
            nowMs < againAt -> {
                store.waiting(first)
                plan()
            }
            nowMs - againAt <= AlarmRules.LATE_MS -> rings(first.copy(since = nowMs, againAt = null), emptyList(), Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()))
            else -> unheard(first)
        }
    }

    /** Ends the sleep after a snooze of the alarm [id], in front or behind, so that it does not ring again. */
    private fun wake(id: String) {
        store.sleepers(store.sleepers.value.filterNot { it.alarmId == id })
        val waiting = store.waiting.value ?: return
        if (waiting.alarmId == id && waiting.againAt != null) {
            store.waiting(null)
            next()
        }
    }

    /** Alarms [rung] whose minutes passed while the phone was off: done with as having rung, and said to be missed in one notice. */
    private fun missed(rung: List<Alarm>) {
        doneRinging(rung, null)
        plan()
        ClockNotifications.missed(context, RingWords.missedMany(rung.map { RingWords.missed(it.id, it, "", is24(), Locale.getDefault()) }), ClockSection.Alarms)
    }

    /**
     * [alarms] are done with as having rung. Only the one with [shown] is named while it waits
     * for the owner, so one another app asked for among the rest goes from the list at once.
     */
    private fun doneRinging(alarms: List<Alarm>, shown: String?) {
        if (alarms.isEmpty()) return
        store.keep(AlarmRules.afterRinging(store.alarms.value, alarms).filterNot { it.asked && it.id != shown })
    }

    /**
     * Nothing rings for [waiting] any more: it is let go from wherever it waits, the owner is
     * told it went unheard, and what slept behind takes its turn.
     */
    private fun unheard(waiting: Waiting) {
        // Named while it is still on the list: an alarm asked for goes from it below.
        val words = RingWords.missed(waiting.alarmId, alarm(waiting.alarmId), store.timer.value.name, is24(), Locale.getDefault())
        if (store.waiting.value == waiting) store.waiting(null)
        store.sleepers(store.sleepers.value.filterNot { it == waiting })
        retire(waiting.alarmId)
        plan()
        ClockNotifications.missed(context, words, if (waiting.alarmId == null) ClockSection.Timer else ClockSection.Alarms)
        next()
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
     * return. An alarm already on the list set just so is switched on rather than copied. Nothing
     * is done while the saved alarms cannot be read.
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

    /**
     * Another app's SET_TIMER with its UI to be shown: a timer idle is laid out [lengthMs] long
     * and named [name], ready to start. One running or held is left as it stands, as nothing has
     * been confirmed by the owner.
     */
    fun offerTimerLength(lengthMs: Long, name: String) {
        val timer = store.timer.value
        if (timer.endsAt != null || timer.leftMs != null) return
        store.keep(TimerRules.ofLength(lengthMs, name))
        plan()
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

    private fun moment() = Now(SystemClock.elapsedRealtime(), System.currentTimeMillis(), boot)

    // Which start-up of the phone this is, as the uptime starts again at each. Read once: the
    // stopwatch asks with every frame it shows.
    private val boot: Int by lazy {
        try {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT)
        } catch (e: Settings.SettingNotFoundException) {
            0
        }
    }

    private fun nowMs(): Long = timeNow().toInstant().toEpochMilli()

    private fun is24(): Boolean = DateFormat.is24HourFormat(context)

    private fun manager(): AlarmManager? = context.getSystemService(AlarmManager::class.java)

    private fun exact(manager: AlarmManager): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()

    private companion object {
        const val Tag = "Clock"
    }
}
