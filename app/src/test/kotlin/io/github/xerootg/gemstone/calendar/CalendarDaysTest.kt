package io.github.xerootg.gemstone.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

class CalendarDaysTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val day = LocalDate.of(2026, 12, 7)
    private val twelve = TimeSetting(zone, is24 = false, Locale.US)
    private val twentyFour = TimeSetting(zone, is24 = true, Locale.US)

    private fun at(date: LocalDate, hour: Int, minute: Int = 0, z: ZoneId = zone) =
        LocalDateTime.of(date, java.time.LocalTime.of(hour, minute)).atZone(z).toInstant().toEpochMilli()

    private fun utcMidnight(date: LocalDate) = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private var nextId = 1L
    private fun timed(title: String, begin: Long, end: Long) = CalendarEvent(nextId++, begin, end, title, "", allDay = false, color = 0)
    private fun allDay(title: String, first: LocalDate, lastExclusive: LocalDate) =
        CalendarEvent(nextId++, utcMidnight(first), utcMidnight(lastExclusive), title, "", allDay = true, color = 0)

    @Test
    fun timedEventsStandInTheOrderTheyHappenAfterTheAllDayBand() {
        val lunch = timed("lunch", at(day, 12), at(day, 13))
        val standUp = timed("stand-up", at(day, 9), at(day, 9, 15))
        val review = timed("review", at(day, 9), at(day, 10))
        val holiday = allDay("holiday", day, day.plusDays(1))
        val plan = CalendarDays.plan(listOf(lunch, review, holiday, standUp), day, zone)
        assertEquals(listOf("holiday"), plan.allDay.map { it.event.title })
        // Same start: the shorter first.
        assertEquals(listOf("stand-up", "review", "lunch"), plan.timed.map { it.event.title })
    }

    @Test
    fun anAllDayEventKeepsItsDatesWhateverTheZone() {
        val holiday = allDay("holiday", day, day.plusDays(1))
        for (z in listOf(zone, ZoneId.of("Pacific/Auckland"), ZoneId.of("Pacific/Honolulu"), ZoneOffset.UTC)) {
            assertEquals(listOf("holiday"), CalendarDays.plan(listOf(holiday), day, z).allDay.map { it.event.title })
            assertTrue(CalendarDays.plan(listOf(holiday), day.minusDays(1), z).isEmpty)
            assertTrue(CalendarDays.plan(listOf(holiday), day.plusDays(1), z).isEmpty)
        }
    }

    @Test
    fun aMultiDayAllDayEventStandsOnEachOfItsDays() {
        val trip = allDay("trip", day, day.plusDays(3))
        val lines = (0..2).map { CalendarDays.timeLine(CalendarDays.plan(listOf(trip), day.plusDays(it.toLong()), zone).allDay.single(), twelve) }
        assertEquals(listOf("all day (day 1 of 3)", "all day (day 2 of 3)", "all day (day 3 of 3)"), lines)
        assertTrue(CalendarDays.plan(listOf(trip), day.plusDays(3), zone).isEmpty)
    }

    @Test
    fun aTimedEventFromMidnightToMidnightJoinsTheBand() {
        val wholeDay = timed("whole day", at(day, 0), at(day.plusDays(1), 0))
        val plan = CalendarDays.plan(listOf(wholeDay), day, zone)
        assertTrue(plan.timed.isEmpty())
        assertEquals("all day", CalendarDays.timeLine(plan.allDay.single(), twelve))
        // Running on to midnight after a day it starts in, it covers the next day whole as well.
        val shift = timed("shift", at(day, 9), at(day.plusDays(2), 0))
        assertEquals("all day (day 2 of 2)", CalendarDays.timeLine(CalendarDays.plan(listOf(shift), day.plusDays(1), zone).allDay.single(), twelve))
    }

    @Test
    fun aTimedEventOverSeveralDaysStartsEndsAndRunsThroughTheDaysBetween() {
        val conference = timed("conference", at(day, 18), at(day.plusDays(2), 11))
        val first = CalendarDays.plan(listOf(conference), day, zone)
        val middle = CalendarDays.plan(listOf(conference), day.plusDays(1), zone)
        val last = CalendarDays.plan(listOf(conference), day.plusDays(2), zone)
        assertEquals("from 6:00 pm (day 1 of 3)", CalendarDays.timeLine(first.timed.single(), twelve))
        // Through the whole middle day it has no time there, so it joins the band.
        assertTrue(middle.timed.isEmpty())
        assertEquals("all day (day 2 of 3)", CalendarDays.timeLine(middle.allDay.single(), twelve))
        assertEquals("until 11:00 am (day 3 of 3)", CalendarDays.timeLine(last.timed.single(), twelve))
        // Sorted by where it starts on that day: the morning's end comes before a ten o'clock start.
        val ten = timed("ten", at(day.plusDays(2), 10), at(day.plusDays(2), 10, 30))
        assertEquals(listOf("conference", "ten"), CalendarDays.plan(listOf(ten, conference), day.plusDays(2), zone).timed.map { it.event.title })
    }

    @Test
    fun anEventEndingAtMidnightDoesNotReachTheNextDay() {
        val party = timed("party", at(day, 20), at(day.plusDays(1), 0))
        assertEquals(1, CalendarDays.plan(listOf(party), day, zone).timed.size)
        assertTrue(CalendarDays.plan(listOf(party), day.plusDays(1), zone).isEmpty)
        assertEquals("8:00 pm – 12:00 am", CalendarDays.timeLine(CalendarDays.plan(listOf(party), day, zone).timed.single(), twelve))
    }

    @Test
    fun timesFollowThePhonesClock() {
        val talk = timed("talk", at(day, 14, 5), at(day, 15, 30))
        val placed = CalendarDays.plan(listOf(talk), day, zone).timed.single()
        assertEquals("2:05 pm – 3:30 pm", CalendarDays.timeLine(placed, twelve))
        assertEquals("14:05 – 15:30", CalendarDays.timeLine(placed, twentyFour))
        val there = placed.copy(event = talk.copy(place = " room 4 "))
        assertEquals("14:05 – 15:30 · room 4", CalendarDays.detail(there, twentyFour))
    }

    @Test
    fun steppingDaysAcrossTheClockChangesKeepsWholeDays() {
        // The clocks go forward on 8 March 2026 and back on 1 November 2026 there.
        val spring = LocalDate.of(2026, 3, 7)
        val autumn = LocalDate.of(2026, 10, 31)
        val hours = { d: LocalDate -> CalendarDays.bounds(d, zone).let { Duration.ofMillis(it.second - it.first).toHours() } }
        assertEquals(24, hours(spring))
        assertEquals(23, hours(spring.plusDays(1)))
        assertEquals(24, hours(spring.plusDays(2)))
        assertEquals(25, hours(autumn.plusDays(1)))
        // Each step's day ends where the next one starts.
        var d = spring
        repeat(3) {
            assertEquals(CalendarDays.bounds(d, zone).second, CalendarDays.bounds(d.plusDays(1), zone).first)
            d = d.plusDays(1)
        }
        // Late on the short day and early on the long night stay on their own days.
        val changeDay = spring.plusDays(1)
        val late = timed("late", at(changeDay, 23, 30), at(changeDay, 23, 45))
        val early = timed("early", at(changeDay.plusDays(1), 0, 30), at(changeDay.plusDays(1), 1))
        assertEquals(listOf("late"), CalendarDays.plan(listOf(late, early), changeDay, zone).timed.map { it.event.title })
        assertEquals(listOf("early"), CalendarDays.plan(listOf(late, early), changeDay.plusDays(1), zone).timed.map { it.event.title })
        val nine = timed("nine", at(changeDay, 9), at(changeDay, 10))
        assertEquals("9:00 am – 10:00 am", CalendarDays.timeLine(CalendarDays.plan(listOf(nine), changeDay, zone).timed.single(), twelve))
        val wholeShortDay = allDay("away", changeDay, changeDay.plusDays(1))
        assertEquals(1, CalendarDays.plan(listOf(wholeShortDay), changeDay, zone).allDay.size)
    }

    @Test
    fun theAgendaGroupsByDayAndLeavesOutWhatIsOver() {
        val now = at(day, 12)
        val morning = timed("morning", at(day, 9), at(day, 10))
        val afternoon = timed("afternoon", at(day, 15), at(day, 16))
        val trip = allDay("trip", day.plusDays(1), day.plusDays(3))
        val later = timed("later", at(day.plusDays(5), 8), at(day.plusDays(5), 9))
        val tooLate = timed("too late", at(day.plusDays(9), 8), at(day.plusDays(9), 9))
        val days = CalendarDays.agenda(listOf(later, trip, afternoon, morning, tooLate), day, 7, zone, now)
        assertEquals(listOf(day, day.plusDays(1), day.plusDays(2), day.plusDays(5)), days.map { it.date })
        assertEquals(listOf("afternoon"), days[0].timed.map { it.event.title })
        assertEquals(listOf("trip"), days[1].allDay.map { it.event.title })
        assertEquals(listOf("trip"), days[2].allDay.map { it.event.title })
        assertEquals(listOf("later"), days[3].timed.map { it.event.title })
        // A day whose only event is over does not show at all.
        assertTrue(CalendarDays.agenda(listOf(morning), day, 7, zone, now).isEmpty())
        // An event that began before the agenda's first day still shows on it.
        val running = timed("running", at(day.minusDays(1), 20), at(day, 13))
        assertEquals(listOf("running"), CalendarDays.agenda(listOf(running), day, 7, zone, now).single().timed.map { it.event.title })
    }

    @Test
    fun agendaHeadingsNameTodayAndTomorrow() {
        assertEquals("today", CalendarDays.heading(day, day, Locale.US))
        assertEquals("tomorrow", CalendarDays.heading(day.plusDays(1), day, Locale.US))
        assertEquals("wednesday, december 9", CalendarDays.heading(day.plusDays(2), day, Locale.US))
        assertEquals("friday, january 1, 2027", CalendarDays.heading(LocalDate.of(2027, 1, 1), day, Locale.US))
        assertEquals("in 3 days", CalendarDays.relative(day.plusDays(3), day))
        assertEquals("2 days ago", CalendarDays.relative(day.minusDays(2), day))
    }

    @Test
    fun dayCaptionNamesTheDateAndHowFarItIsFromToday() {
        assertEquals("monday, december 7 · today", CalendarDays.caption(day, day, Locale.US))
        assertEquals("wednesday, december 9 · in 2 days", CalendarDays.caption(day.plusDays(2), day, Locale.US))
        assertEquals("sunday, december 6 · yesterday", CalendarDays.caption(day.minusDays(1), day, Locale.US))
        // Another year's date gives up its weekday for the year, so the distance stays in view.
        assertEquals("january 1, 2027 · in 25 days", CalendarDays.caption(LocalDate.of(2027, 1, 1), day, Locale.US))
        assertEquals("september 29, 2027 · in 296 days", CalendarDays.caption(LocalDate.of(2027, 9, 29), day, Locale.US))
    }

    @Test
    fun nowStandsBeforeTheFirstEventNotYetStarted() {
        val a = timed("a", at(day, 9), at(day, 10))
        val b = timed("b", at(day, 11), at(day, 13))
        val c = timed("c", at(day, 15), at(day, 16))
        val timed = CalendarDays.plan(listOf(a, b, c), day, zone).timed
        assertEquals(0, CalendarDays.nowIndex(timed, at(day, 8)))
        // During b, b stays above now.
        assertEquals(2, CalendarDays.nowIndex(timed, at(day, 12)))
        assertEquals(3, CalendarDays.nowIndex(timed, at(day, 17)))
    }

    @Test
    fun todayAheadIsEmptyOnceTheDayIsOver() {
        val a = timed("a", at(day, 9), at(day, 10))
        val holiday = allDay("holiday", day, day.plusDays(1))
        assertTrue(CalendarDays.ahead(CalendarDays.plan(emptyList(), day, zone), at(day, 8)).isEmpty())
        assertTrue(CalendarDays.ahead(CalendarDays.plan(listOf(a), day, zone), at(day, 11)).isEmpty())
        assertEquals(listOf("holiday", "a"), CalendarDays.ahead(CalendarDays.plan(listOf(a, holiday), day, zone), at(day, 9, 30)).map { it.event.title })
        assertFalse(CalendarDays.ahead(CalendarDays.plan(listOf(holiday), day, zone), at(day, 23)).isEmpty())
    }

    @Test
    fun aNewEventStartsAtTheNextHourTodayAndAtNineOnOtherDays() {
        assertEquals(at(day, 15), CalendarDays.newEventStart(day, at(day, 14, 20), zone))
        assertEquals(at(day.plusDays(1), 9), CalendarDays.newEventStart(day.plusDays(1), at(day, 14, 20), zone))
    }

    @Test
    fun aNewEventStartsOnAWholeHourAcrossAHalfHourClockChange() {
        val halfHour = ZoneId.of("Australia/Lord_Howe")
        fun local(date: LocalDate, hour: Int, minute: Int = 0) = date.atTime(hour, minute).atZone(halfHour).toInstant().toEpochMilli()
        // Clocks go from 2:00 to 2:30: two o'clock never happens, so the next whole hour is three.
        val forward = LocalDate.of(2026, 10, 4)
        assertEquals(local(forward, 3), CalendarDays.newEventStart(forward, local(forward, 1, 45), halfHour))
        // Clocks go back from 2:00 to 1:30: a quarter to two the second time round still leads to two.
        val back = LocalDate.of(2026, 4, 5)
        val secondQuarterToTwo = back.atTime(1, 45).atZone(halfHour).withLaterOffsetAtOverlap().toInstant().toEpochMilli()
        assertEquals(local(back, 2), CalendarDays.newEventStart(back, secondQuarterToTwo, halfHour))
    }

    @Test
    fun aNewEventNeverStartsInThePastAcrossATwoHourRollback() {
        // Clocks go back two hours from 3:00 to 1:00: two o'clock happens twice. A quarter to two
        // the second time round leads to the second two o'clock, not the one 105 minutes ago.
        val troll = ZoneId.of("Antarctica/Troll")
        val day = LocalDate.of(2026, 10, 25)
        val now = day.atTime(1, 45).atZone(troll).withLaterOffsetAtOverlap().toInstant().toEpochMilli()
        val start = CalendarDays.newEventStart(day, now, troll)
        assertTrue(start > now)
        assertEquals(day.atTime(2, 0).atZone(troll).withLaterOffsetAtOverlap().toInstant().toEpochMilli(), start)
    }
}
