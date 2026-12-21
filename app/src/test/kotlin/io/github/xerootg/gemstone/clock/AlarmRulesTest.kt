package io.github.xerootg.gemstone.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale

/** When an alarm rings, and the words it is shown in. */
class AlarmRulesTest {
    private val york: ZoneId = ZoneId.of("America/New_York")
    private val us = Locale.US

    // A Monday afternoon.
    private val monday = ZonedDateTime.of(2026, 12, 21, 14, 7, 0, 0, york)
    private val everyDay = setOf(1, 2, 3, 4, 5, 6, 7)

    private fun at(hour: Int, minute: Int, second: Int = 0): ZonedDateTime = monday.withHour(hour).withMinute(minute).withSecond(second)

    private fun alarm(hour: Int, minute: Int = 0, days: Set<Int> = emptySet(), on: Boolean = true, id: String = "a") =
        Alarm(id, hour * 60 + minute, days, on)

    /** The clock's reading of a time of day on Monday's date, as an instant. */
    private fun ring(hour: Int, minute: Int) = at(hour, minute).toInstant()

    private fun dayLater(instant: java.time.Instant) = instant.plusSeconds(24 * 60 * 60)

    @Test
    fun anAlarmSwitchedOffNeverRings() {
        assertNull(AlarmRules.next(alarm(7, 30, on = false), at(6, 0)))
        assertNull(AlarmRules.next(listOf(alarm(7, 30, on = false)), at(6, 0)))
    }

    @Test
    fun aOneTimeAlarmRingsLaterTodayOrTomorrow() {
        val alarm = alarm(15, 0)
        assertEquals(ring(15, 0), AlarmRules.next(alarm, at(14, 7))!!.toInstant())
        // Never at the very minute it is asked about, so one saved on its own minute waits a day.
        assertEquals(dayLater(ring(15, 0)), AlarmRules.next(alarm, at(15, 0))!!.toInstant())
        assertEquals(ring(15, 0), AlarmRules.next(alarm, at(14, 59, 59))!!.toInstant())
    }

    @Test
    fun aRepeatingAlarmRingsOnItsDaysOnly() {
        val workday = alarm(7, 0, setOf(1))
        // Monday afternoon: the next Monday.
        assertEquals(ZonedDateTime.of(2026, 12, 28, 7, 0, 0, 0, york).toInstant(), AlarmRules.next(workday, at(18, 0))!!.toInstant())
        val monWedFri = alarm(7, 0, setOf(1, 3, 5))
        assertEquals(ring(7, 0), AlarmRules.next(monWedFri, at(6, 0))!!.toInstant())
        // Gone past Monday's: Wednesday.
        assertEquals(ZonedDateTime.of(2026, 12, 23, 7, 0, 0, 0, york).toInstant(), AlarmRules.next(monWedFri, at(8, 0))!!.toInstant())
    }

    @Test
    fun anHourTheClockJumpsOverRingsWhereItMovesTo() {
        // The night the clock is put forward, half past two lasts no time at all: it is half past three then.
        val now = ZonedDateTime.of(2026, 3, 8, 0, 0, 0, 0, york)
        val at = AlarmRules.next(alarm(2, 30), now)!!
        assertEquals(ZonedDateTime.of(2026, 3, 8, 3, 30, 0, 0, york).toInstant(), at.toInstant())
    }

    @Test
    fun anHourTheClockGoesThroughTwiceRingsTheFirstTime() {
        // The night the clock is put back, half past one comes twice: the first.
        val now = ZonedDateTime.of(2026, 11, 1, 0, 30, 0, 0, york)
        val at = AlarmRules.next(alarm(1, 30), now)!!
        // Half past one by the summer clock, which is half past five in Greenwich.
        assertEquals(ZonedDateTime.of(2026, 11, 1, 5, 30, 0, 0, ZoneOffset.UTC).toInstant(), at.toInstant())
    }

    @Test
    fun theFirstDueWinsAndOfTwoAlikeTheOneHigherOnTheList() {
        val late = alarm(9, 0, id = "late")
        val early = alarm(8, 0, id = "early")
        val twin = alarm(8, 0, id = "twin")
        assertEquals("early", AlarmRules.next(listOf(late, early, twin), at(6, 0))!!.alarm.id)
        assertEquals(ring(8, 0), AlarmRules.next(listOf(late, early, twin), at(6, 0))!!.at.toInstant())
        assertNull(AlarmRules.next(emptyList(), at(6, 0)))
    }

    @Test
    fun alarmsSetAlikeRingTogether() {
        val daily = alarm(7, 30, everyDay)
        val once = alarm(7, 30, id = "once")
        val later = alarm(8, 0, id = "later")
        val due = AlarmRules.next(daily, at(6, 0))!!
        assertEquals(listOf(daily, once), AlarmRules.together(daily, due, listOf(once, later, daily)))
    }

    @Test
    fun onceRungAOneTimeAlarmIsSwitchedOffAndARepeatingOneStays() {
        val once = alarm(7, 30, id = "once")
        val daily = alarm(7, 30, everyDay, id = "daily")
        val asked = alarm(7, 30, id = "asked").copy(asked = true)
        val other = alarm(9, 0, id = "other")
        // One another app asked for is kept with it, until it is dismissed.
        assertEquals(
            listOf(once.copy(on = false), daily, asked.copy(on = false), other),
            AlarmRules.afterRinging(listOf(once, daily, asked, other), listOf(once, daily, asked)),
        )
    }

    @Test
    fun aNewAlarmStartsAtTheNextHalfHour() {
        assertEquals(14 * 60 + 30, AlarmRules.nextHalfHour(at(14, 7)))
        assertEquals(15 * 60, AlarmRules.nextHalfHour(at(14, 40)))
        // On a half hour already, the next one.
        assertEquals(15 * 60, AlarmRules.nextHalfHour(at(14, 30)))
        assertEquals(0, AlarmRules.nextHalfHour(at(23, 50)))
    }

    @Test
    fun aTimeIsWrittenInThePhonesOwnForm() {
        assertEquals("7:30 am", AlarmRules.clock(7 * 60 + 30, is24 = false, locale = us))
        assertEquals("12:00 am", AlarmRules.clock(0, is24 = false, locale = us))
        assertEquals("1:00 pm", AlarmRules.clock(13 * 60, is24 = false, locale = us))
        assertEquals("7:30", AlarmRules.clock(7 * 60 + 30, is24 = true, locale = us))
        assertEquals("0:05", AlarmRules.clock(5, is24 = true, locale = us))
    }

    @Test
    fun whenAnAlarmIsDueSaysTheTimeAndTheDay() {
        val alarm = alarm(7, 30, everyDay)
        val tomorrow = Due(alarm, ZonedDateTime.of(2026, 12, 22, 7, 30, 0, 0, york))
        assertEquals("7:30 am tomorrow", AlarmRules.dueLine(tomorrow, at(19, 0), is24 = false, locale = us))
        val sameDay = Due(alarm, at(7, 30))
        assertEquals("7:30 am today", AlarmRules.dueLine(sameDay, at(6, 0), is24 = false, locale = us))
        val later = Due(alarm, ZonedDateTime.of(2026, 12, 24, 7, 30, 0, 0, york))
        assertEquals("7:30 am thursday", AlarmRules.dueLine(later, at(6, 0), is24 = false, locale = us))
    }

    @Test
    fun aTwelveHourClockSplitsTheDayInHalves() {
        assertEquals(12 to false, AlarmRules.twelveHour(0 * 60 + 5))
        assertEquals(12 to true, AlarmRules.twelveHour(12 * 60))
        assertEquals(1 to true, AlarmRules.twelveHour(13 * 60))
        assertEquals(11 to false, AlarmRules.twelveHour(11 * 60 + 59))
        assertEquals(6 to true, AlarmRules.twelveHour(18 * 60 + 45))
    }

    @Test
    fun aTypedTimeReadsTheSameOnEitherClock() {
        assertEquals(7 * 60 + 30, AlarmRules.typed("7", "30", afternoon = false, is24 = false))
        assertEquals(7 * 60 + 5, AlarmRules.typed(" 07 ", "05", afternoon = false, is24 = true))
        // Twelve is the start of both halves.
        assertEquals(0, AlarmRules.typed("12", "00", afternoon = false, is24 = false))
        assertEquals(12 * 60, AlarmRules.typed("12", "00", afternoon = true, is24 = false))
        assertEquals(23 * 60 + 59, AlarmRules.typed("11", "59", afternoon = true, is24 = false))
        assertEquals(18 * 60 + 45, AlarmRules.typed("18", "45", afternoon = false, is24 = true))
        assertNull(AlarmRules.typed("0", "30", afternoon = false, is24 = false))
        assertNull(AlarmRules.typed("13", "30", afternoon = false, is24 = false))
        assertNull(AlarmRules.typed("24", "0", afternoon = false, is24 = true))
        assertNull(AlarmRules.typed("7", "60", afternoon = false, is24 = true))
        assertNull(AlarmRules.typed("", "30", afternoon = false, is24 = true))
        assertNull(AlarmRules.typed("seven", "30", afternoon = false, is24 = true))
    }

    @Test
    fun daysComeInSetsAndInWords() {
        assertEquals(AlarmRules.Days.ONCE, AlarmRules.preset(emptySet()))
        assertEquals(AlarmRules.Days.EVERY_DAY, AlarmRules.preset(everyDay))
        assertEquals(AlarmRules.Days.WEEKDAYS, AlarmRules.preset(setOf(1, 2, 3, 4, 5)))
        assertEquals(AlarmRules.Days.WEEKENDS, AlarmRules.preset(setOf(6, 7)))
        assertNull(AlarmRules.preset(setOf(1, 3)))
        assertEquals("once", AlarmRules.days(emptySet(), us))
        assertEquals("weekdays", AlarmRules.days(setOf(1, 2, 3, 4, 5), us))
        assertEquals("monday, wednesday, friday", AlarmRules.days(setOf(3, 1, 5), us))
        assertEquals("sunday", AlarmRules.days(setOf(7), us))
    }

    @Test
    fun theDaysOneByOneAreForAChoiceOfTheOwnersOwn() {
        // A ready-made set is chosen by its place, unless the days are being picked one by one:
        // then the owner's own choice stands chosen, whatever the days are, so that it can be
        // reached from a ready-made set and keep those days to start from.
        assertEquals(AlarmRules.Days.ONCE.ordinal, AlarmRules.chosenSet(emptySet(), own = false))
        assertEquals(AlarmRules.Days.WEEKDAYS.ordinal, AlarmRules.chosenSet(setOf(1, 2, 3, 4, 5), own = false))
        assertEquals(AlarmRules.OWN_DAYS, AlarmRules.chosenSet(setOf(1, 3), own = false))
        assertEquals(AlarmRules.OWN_DAYS, AlarmRules.chosenSet(setOf(1, 2, 3, 4, 5), own = true))
    }

    @Test
    fun everyAlarmOnIsAskedForWithItsNextMinuteTheFirstDueFirst() {
        val eight = alarm(8, 0, everyDay, id = "eight")
        val seven = alarm(7, 0, everyDay, id = "seven")
        val off = alarm(6, 0, everyDay, id = "off", on = false)
        assertEquals(
            listOf(Planned("seven", ring(7, 0).toEpochMilli()), Planned("eight", ring(8, 0).toEpochMilli())),
            AlarmRules.planned(listOf(eight, off, seven), at(6, 0)),
        )
        assertEquals(emptyList<Planned>(), AlarmRules.planned(emptyList(), at(6, 0)))
    }

    @Test
    fun theWeekStartsWhereTheLanguageStartsIt() {
        assertEquals(7, AlarmRules.week(us).first())
        assertEquals(listOf(7, 1, 2, 3, 4, 5, 6), AlarmRules.week(us))
        assertEquals(1, AlarmRules.week(Locale.FRANCE).first())
    }

    @Test
    fun anAlarmFromAnotherShapeIsReadAsOneThisVersionCanRing() {
        val saved = Alarm("a", 25 * 60, setOf(0, 2, 9)).tidy()
        assertEquals(AlarmRules.LAST_MINUTE, saved.minuteOfDay)
        assertEquals(setOf(2), saved.days)
    }
}
