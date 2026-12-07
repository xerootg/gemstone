package io.github.xerootg.gemstone.calendar

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * One occurrence of an event, as the phone's calendar expands it: a repeating event is one of
 * these for each time it falls. [begin] and [end] are instants in milliseconds; for an all-day
 * event they are midnights in UTC that stand for dates, whatever the phone's time zone.
 * [color] is the event's own colour, or its calendar's.
 */
data class CalendarEvent(
    val id: Long,
    val begin: Long,
    val end: Long,
    val title: String,
    val place: String,
    val allDay: Boolean,
    val color: Int,
) {
    /** Tells occurrences of one repeating event apart. */
    val key: String get() = "$id@$begin"
}

/**
 * How one event stands on one day. [allDay] puts it in the band at the top: an all-day event,
 * or a timed one that runs through the whole day. [startsBefore] and [endsAfter] say it began
 * on an earlier day or goes on to a later one; [dayOf] of [days] is which of its days this is.
 */
data class DayEvent(
    val event: CalendarEvent,
    val allDay: Boolean,
    val startsBefore: Boolean,
    val endsAfter: Boolean,
    val dayOf: Int,
    val days: Int,
)

/** One day's events: the all-day band first, then the timed ones in the order they happen there. */
data class DayPlan(val date: LocalDate, val allDay: List<DayEvent>, val timed: List<DayEvent>) {
    val isEmpty: Boolean get() = allDay.isEmpty() && timed.isEmpty()
}

/** The time zone, clock and language times and dates are shown in. */
data class TimeSetting(val zone: ZoneId, val is24: Boolean, val locale: Locale)

/** Placing events on days, and the words for their times and dates. Pure, so it can be checked without a phone. */
object CalendarDays {
    /** The first and last instant of [date] in [zone], the last exclusive: 23 or 25 hours across a clock change. */
    fun bounds(date: LocalDate, zone: ZoneId): Pair<Long, Long> =
        date.atStartOfDay(zone).toInstant().toEpochMilli() to date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    /**
     * The days [event] covers in [zone], the last exclusive. An all-day event keeps its dates
     * wherever the phone is. A timed one ending at midnight does not reach the next day; one
     * with no length still takes the day it falls on.
     */
    fun dates(event: CalendarEvent, zone: ZoneId): Pair<LocalDate, LocalDate> {
        if (event.allDay) {
            val first = utcDate(event.begin)
            val last = utcDate(event.end)
            return first to (if (last > first) last else first.plusDays(1))
        }
        val first = localDate(event.begin, zone)
        val last = if (event.end > event.begin) localDate(event.end - 1, zone).plusDays(1) else first.plusDays(1)
        return first to last
    }

    /** [events] as they stand on [date]. */
    fun plan(events: List<CalendarEvent>, date: LocalDate, zone: ZoneId): DayPlan {
        val (dayStart, dayEnd) = bounds(date, zone)
        val band = ArrayList<DayEvent>()
        val timed = ArrayList<DayEvent>()
        for (event in events) {
            val (first, last) = dates(event, zone)
            if (date < first || date >= last) continue
            val days = ChronoUnit.DAYS.between(first, last).toInt()
            val dayOf = ChronoUnit.DAYS.between(first, date).toInt() + 1
            if (event.allDay) {
                band += DayEvent(event, true, date > first, date < last.minusDays(1), dayOf, days)
                continue
            }
            val before = event.begin < dayStart
            val after = event.end > dayEnd
            // Running through the whole day, a timed event has no time to show there; one from
            // midnight to midnight covers it too.
            val whole = event.begin <= dayStart && event.end >= dayEnd
            (if (whole) band else timed) += DayEvent(event, whole, before, after, dayOf, days)
        }
        band.sortWith(compareBy<DayEvent>({ it.event.begin }, { it.event.title }, { it.event.id }))
        timed.sortWith(compareBy<DayEvent>({ maxOf(it.event.begin, dayStart) }, { it.event.end }, { it.event.title }, { it.event.id }))
        return DayPlan(date, band, timed)
    }

    /**
     * The days from [from] for [days] days that have anything on them, each as [plan] places it,
     * so an event of several days shows under each of them. On [from], timed events that ended
     * by [now] are left out: the agenda is what is still to come.
     */
    fun agenda(events: List<CalendarEvent>, from: LocalDate, days: Int, zone: ZoneId, now: Long): List<DayPlan> {
        val end = from.plusDays(days.toLong())
        val byDay = sortedMapOf<LocalDate, MutableList<CalendarEvent>>()
        for (event in events) {
            val (first, last) = dates(event, zone)
            var date = maxOf(first, from)
            while (date < last && date < end) {
                byDay.getOrPut(date) { ArrayList() } += event
                date = date.plusDays(1)
            }
        }
        return byDay.map { (date, list) ->
            val plan = plan(list, date, zone)
            if (date == from) plan.copy(timed = plan.timed.filter { !over(it, now) }) else plan
        }.filter { !it.isEmpty }
    }

    /** What is still ahead on [plan]'s day at [now]: the all-day band, then the timed events not yet over. */
    fun ahead(plan: DayPlan, now: Long): List<DayEvent> = plan.allDay + plan.timed.filter { !over(it, now) }

    /**
     * Where "now" stands among [timed] (one day's, in order): the index of the first event that
     * has not started by [now], or the end of the list. Events under way stay above it.
     */
    fun nowIndex(timed: List<DayEvent>, now: Long): Int = timed.indexOfFirst { it.event.begin > now }.let { if (it < 0) timed.size else it }

    private fun over(day: DayEvent, now: Long) = if (day.event.end > day.event.begin) day.event.end <= now else day.event.begin < now

    /** A clock time in the phone's own 12 or 24-hour form, in lowercase as the launcher writes. */
    fun clock(millis: Long, setting: TimeSetting): String =
        DateTimeFormatter.ofPattern(if (setting.is24) "H:mm" else "h:mm a", setting.locale)
            .format(Instant.ofEpochMilli(millis).atZone(setting.zone)).lowercase(setting.locale)

    /** When [day] happens on its day, in words: a span of times, or from or until a time for an event of several days. */
    fun timeLine(day: DayEvent, setting: TimeSetting): String {
        val event = day.event
        val span = if (day.days > 1) " (day ${day.dayOf} of ${day.days})" else ""
        return when {
            day.allDay -> "all day$span"
            day.startsBefore -> "until ${clock(event.end, setting)}$span"
            day.endsAfter -> "from ${clock(event.begin, setting)}$span"
            event.end <= event.begin -> clock(event.begin, setting)
            else -> "${clock(event.begin, setting)} – ${clock(event.end, setting)}"
        }
    }

    /** An event row's line: when, then where, when it has a place. */
    fun detail(day: DayEvent, setting: TimeSetting): String =
        listOf(timeLine(day, setting), day.event.place.trim()).filter { it.isNotEmpty() }.joinToString(" · ")

    /** A day's name over its events in the agenda: today and tomorrow by name, other days by date. */
    fun heading(date: LocalDate, today: LocalDate, locale: Locale): String = when (ChronoUnit.DAYS.between(today, date)) {
        0L -> "today"
        1L -> "tomorrow"
        -1L -> "yesterday"
        else -> longDate(date, today, locale)
    }

    /** A date in full, its year only when it is not this year's: "wednesday, december 9". */
    fun longDate(date: LocalDate, today: LocalDate, locale: Locale): String =
        DateTimeFormatter.ofPattern(if (date.year == today.year) "EEEE, MMMM d" else "EEEE, MMMM d, yyyy", locale).format(date).lowercase(locale)

    /**
     * The day page's title: the month and day, its year only when it is not this year's. The
     * weekday goes on the line under it, so the day number is never the part cut at the edge.
     */
    fun titleDate(date: LocalDate, today: LocalDate, locale: Locale): String =
        DateTimeFormatter.ofPattern(if (date.year == today.year) "MMMM d" else "MMMM d, yyyy", locale).format(date).lowercase(locale)

    /** The line under the day page's title: the weekday, then how far the day is from today. */
    fun dayLine(date: LocalDate, today: LocalDate, locale: Locale): String =
        DateTimeFormatter.ofPattern("EEEE", locale).format(date).lowercase(locale) + " · " + relative(date, today)

    /** How far [date] is from [today], in words. */
    fun relative(date: LocalDate, today: LocalDate): String = when (val days = ChronoUnit.DAYS.between(today, date)) {
        0L -> "today"
        1L -> "tomorrow"
        -1L -> "yesterday"
        else -> if (days > 0) "in $days days" else "${-days} days ago"
    }

    /** Where a new event starts on [date]: the next whole hour when that is today, nine in the morning on other days. */
    fun newEventStart(date: LocalDate, now: Long, zone: ZoneId): Long {
        val clock = Instant.ofEpochMilli(now).atZone(zone)
        if (clock.toLocalDate() != date) return date.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        // Whole hours on the clock face, not elapsed ones, skipping an hour a clock change jumps
        // past: where the offset moves by half an hour, an elapsed hour lands on the half.
        var next = clock.toLocalDateTime().truncatedTo(ChronoUnit.HOURS).plusHours(1)
        while (zone.rules.getValidOffsets(next).isEmpty()) next = next.plusHours(1)
        // In a clock rollback the hour can happen twice: take the one with the clock's present
        // offset, so the event never starts in the past.
        var start = ZonedDateTime.ofLocal(next, zone, clock.offset)
        while (!start.toInstant().isAfter(clock.toInstant())) start = ZonedDateTime.ofLocal(start.toLocalDateTime().plusHours(1), zone, clock.offset)
        return start.toInstant().toEpochMilli()
    }

    private fun utcDate(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

    private fun localDate(millis: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
}
