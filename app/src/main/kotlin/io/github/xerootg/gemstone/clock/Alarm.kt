package io.github.xerootg.gemstone.clock

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import java.util.Locale

/** The sound of an alarm that stays silent; see [Alarm.sound]. */
const val SILENT = "silent"

/**
 * One alarm the owner keeps: the time of day it rings, as minutes after midnight ([minuteOfDay]);
 * the days it repeats on, counted as the week's java.time gives them (monday 1 to sunday 7), or
 * none for one that rings once at the next of its times and is then switched off; whether it is
 * on; a name; the sound, which is the phone's own alarm sound when null, [SILENT], or a
 * ringtone's address; and whether it vibrates. One another app asked for ([asked]) that repeats
 * on no day goes from the list once it has rung and been dismissed. [id] never changes, so what
 * Android is told to ring is this alarm, through its edits.
 */
@Serializable
data class Alarm(
    val id: String,
    val minuteOfDay: Int,
    val days: Set<Int> = emptySet(),
    val on: Boolean = true,
    val name: String = "",
    val sound: String? = null,
    val vibrate: Boolean = true,
    val asked: Boolean = false,
) {
    val hour: Int get() = minuteOfDay / 60

    val minute: Int get() = minuteOfDay % 60

    /**
     * The alarm as this version can ring it: a time of day and days of the week, however a
     * hand-edited or later-version list reads.
     */
    fun tidy(): Alarm = copy(minuteOfDay = minuteOfDay.coerceIn(0, AlarmRules.LAST_MINUTE), days = days.filter { it in 1..7 }.toSet())
}

/** An alarm and when it next rings. */
data class Due(val alarm: Alarm, val at: ZonedDateTime)

/** The rules of alarms: when one rings, and the words it is shown in. Pure, so they can be checked without a phone. */
object AlarmRules {
    /** The last minute of a day. */
    const val LAST_MINUTE = 24 * 60 - 1

    /** How many minutes an alarm sleeps when it is snoozed, where nothing else says. */
    const val SNOOZE_MINUTES = 10

    /**
     * How late Android may bring an alarm for it still to ring. Within this it rings as soon as
     * it comes (a phone that was asleep delivers it a little late); past it the phone was off
     * when it was due, and it counts as missed.
     */
    const val LATE_MS = 60 * 60 * 1000L

    /**
     * When [alarm] next rings after [now], in [now]'s zone: on one of its days when it repeats,
     * and otherwise today or tomorrow. Never at [now] itself, so one saved on its own minute
     * waits a day. An hour the clock jumps over (the night it is put forward) rings at the
     * minute it moves to, and one the clock goes through twice rings the first time.
     */
    fun next(alarm: Alarm, now: ZonedDateTime): ZonedDateTime? {
        if (!alarm.on) return null
        for (ahead in 0L..7L) {
            val date: LocalDate = now.toLocalDate().plusDays(ahead)
            if (alarm.days.isNotEmpty() && date.dayOfWeek.value !in alarm.days) continue
            val at = date.atTime(alarm.hour, alarm.minute).atZone(now.zone)
            if (at.isAfter(now)) return at
        }
        return null
    }

    /** What is due first among [alarms] after [now]; of two due at one minute, the one nearer the top of the list. */
    fun next(alarms: List<Alarm>, now: ZonedDateTime): Due? {
        var first: Due? = null
        for (alarm in alarms) {
            val at = next(alarm, now) ?: continue
            if (first == null || at.isBefore(first.at)) first = Due(alarm, at)
        }
        return first
    }

    /**
     * [alarms] that ring with [alarm] at [at], itself first: every other one due at that very
     * minute, so two set alike are both done with, and neither is left to ring a day late.
     */
    fun together(alarm: Alarm, at: ZonedDateTime, alarms: List<Alarm>): List<Alarm> {
        val before = at.minusNanos(1)
        return listOf(alarm) + alarms.filter { other -> other != alarm && next(other, before)?.isEqual(at) == true }
    }

    /**
     * [alarms] once [rung] have rung: one that repeats stays as it is, and one for a single time
     * is switched off but kept. One another app asked for is kept too until it is dismissed, so
     * that its time and name are there to show while it rings.
     */
    fun afterRinging(alarms: List<Alarm>, rung: Collection<Alarm>): List<Alarm> =
        alarms.map { alarm -> if (alarm in rung && alarm.days.isEmpty()) alarm.copy(on = false) else alarm }

    /** The time a new alarm starts with: the next half hour, or midnight past the end of the day. */
    fun nextHalfHour(now: ZonedDateTime): Int {
        val next = (now.hour * 60 + now.minute) / 30 * 30 + 30
        return if (next > LAST_MINUTE) 0 else next
    }

    /** A time of day in the phone's 12 or 24-hour form, in lowercase as the launcher writes. */
    fun clock(minuteOfDay: Int, is24: Boolean, locale: Locale): String =
        DateTimeFormatter.ofPattern(if (is24) "H:mm" else "h:mm a", locale)
            .format(LocalTime.of(minuteOfDay / 60, minuteOfDay % 60))
            .lowercase(locale)

    /** When [due] rings, for a line under a list: the time, then "today", "tomorrow" or its weekday. */
    fun dueLine(due: Due, now: ZonedDateTime, is24: Boolean, locale: Locale): String {
        val date = due.at.toLocalDate()
        val day = when (ChronoUnit.DAYS.between(now.toLocalDate(), date)) {
            0L -> "today"
            1L -> "tomorrow"
            else -> date.dayOfWeek.getDisplayName(TextStyle.FULL, locale).lowercase(locale)
        }
        return "${clock(due.alarm.minuteOfDay, is24, locale)} $day"
    }

    /** [minuteOfDay] as typed on a 12-hour clock: an hour from 1 to 12, and whether it is the afternoon. */
    fun twelveHour(minuteOfDay: Int): Pair<Int, Boolean> {
        val hour = minuteOfDay / 60
        return (when {
            hour == 0 -> 12
            hour > 12 -> hour - 12
            else -> hour
        }) to (hour >= 12)
    }

    /**
     * The time typed as an [hour] and a [minute], on a 12 or 24-hour clock ([afternoon] says pm),
     * as minutes after midnight; null for what is not a time.
     */
    fun typed(hour: String, minute: String, afternoon: Boolean, is24: Boolean): Int? {
        val h = hour.trim().toIntOrNull() ?: return null
        val m = minute.trim().toIntOrNull() ?: return null
        if (m !in 0..59) return null
        return when {
            is24 -> if (h !in 0..23) null else h * 60 + m
            h !in 1..12 -> null
            // Twelve is the start of both halves: 12 am is midnight and 12 pm noon.
            else -> (h % 12 + if (afternoon) 12 else 0) * 60 + m
        }
    }

    /** Sets of days offered together, before the days one by one. */
    enum class Days(val days: Set<Int>, val word: String) {
        ONCE(emptySet(), "once"),
        EVERY_DAY(setOf(1, 2, 3, 4, 5, 6, 7), "every day"),
        WEEKDAYS(setOf(1, 2, 3, 4, 5), "weekdays"),
        WEEKENDS(setOf(6, 7), "weekends"),
    }

    /** The set [days] makes exactly, or null for any other choice of days. */
    fun preset(days: Set<Int>): Days? = Days.entries.firstOrNull { it.days == days }

    /** Where, among the [Days] and after them, the owner's own choice of days stands. */
    val OWN_DAYS: Int get() = Days.entries.size

    /**
     * Which set stands chosen: the owner's own while [own] says the days are being picked one by
     * one (whatever they are, as a ready-made set can be reached that way too), otherwise a
     * ready-made one's place among the [Days], or the owner's own for any other set of days.
     */
    fun chosenSet(days: Set<Int>, own: Boolean): Int = if (own) OWN_DAYS else preset(days)?.ordinal ?: OWN_DAYS

    /**
     * Every alarm on and when it next rings after [now], the first due first: what Android is
     * asked to ring, kept so that a start can tell which were missed while the app was away.
     */
    fun planned(alarms: List<Alarm>, now: ZonedDateTime): List<Planned> =
        alarms.mapNotNull { alarm -> next(alarm, now)?.let { Planned(alarm.id, it.toInstant().toEpochMilli()) } }.sortedBy { it.at }

    fun dayName(day: Int, locale: Locale): String = DayOfWeek.of(day).getDisplayName(TextStyle.FULL, locale).lowercase(locale)

    /** What an alarm repeats on, in words: one of the sets above by its name, or the days themselves. */
    fun days(days: Set<Int>, locale: Locale): String =
        preset(days)?.word ?: days.sorted().joinToString(", ") { dayName(it, locale) }

    /** The days of the week in the order the week starts on for [locale]. */
    fun week(locale: Locale): List<Int> {
        val first = WeekFields.of(locale).firstDayOfWeek.value
        return List(7) { (first - 1 + it) % 7 + 1 }
    }
}
