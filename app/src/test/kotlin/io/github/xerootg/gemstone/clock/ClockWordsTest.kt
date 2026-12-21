package io.github.xerootg.gemstone.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/** How the clock writes a time and says what is ringing, due or missed. */
class ClockWordsTest {
    private val us = Locale.US
    private val york: ZoneId = ZoneId.of("America/New_York")

    // A Monday afternoon.
    private val now = ZonedDateTime.of(2026, 12, 21, 14, 7, 0, 0, york)
    private val alarm = Alarm("a", 7 * 60 + 30, setOf(1, 2, 3, 4, 5), name = "wake up")
    private val due = Due(alarm, ZonedDateTime.of(2026, 12, 22, 7, 30, 0, 0, york))

    private fun whenIs(hour: Int, minute: Int) = ZonedDateTime.of(2026, 12, 22, hour, minute, 0, 0, york).toInstant().toEpochMilli()

    private fun caption(section: ClockSection, due: Due? = this.due, waiting: Waiting? = null, timer: Timer = Timer(1L)) =
        ClockLines.caption(section, due, waiting, timer, now, is24 = false, locale = us)

    @Test
    fun aCountdownIsRoundedUpToTheSecondStillToCome() {
        assertEquals("5:00", ClockText.countdown(5 * 60_000L))
        assertEquals("5:00", ClockText.countdown(5 * 60_000L - 999))
        assertEquals("4:59", ClockText.countdown(5 * 60_000L - 1000))
        assertEquals("10:00", ClockText.countdown(10 * 60_000L - 1))
        assertEquals("0:01", ClockText.countdown(1L))
        assertEquals("0:00", ClockText.countdown(0L))
        assertEquals("0:00", ClockText.countdown(-5L))
        assertEquals("1:00:00", ClockText.countdown(3_600_000L))
        assertEquals("1:01:02", ClockText.countdown(3_661_999L))
        assertEquals("1:01:01", ClockText.countdown(3_661_000L))
    }

    @Test
    fun aReadingCountsToTheHundredth() {
        assertEquals("0:00.00", ClockText.stopwatch(0L))
        assertEquals("0:01.23", ClockText.stopwatch(1_234L))
        assertEquals("0:59.99", ClockText.stopwatch(59_999L))
        assertEquals("1:00.00", ClockText.stopwatch(60_000L))
        assertEquals("59:59.99", ClockText.stopwatch(3_599_999L))
        assertEquals("1:00:05.00", ClockText.stopwatch(3_605_000L))
        assertEquals("1:02:03.01", ClockText.stopwatch(3_723_012L))
    }

    @Test
    fun howLongATimeIsIsSaidInWords() {
        assertEquals("0 seconds", ClockText.length(0L))
        assertEquals("1 second", ClockText.length(1_000L))
        assertEquals("45 seconds", ClockText.length(45_000L))
        assertEquals("5 minutes", ClockText.length(5 * 60_000L))
        assertEquals("2 minutes 5 seconds", ClockText.length(125_000L))
        assertEquals("1 hour", ClockText.length(3_600_000L))
        assertEquals("1 hour 30 minutes", ClockText.length(5_400_000L))
        assertEquals("24 hours", ClockText.length(TimerRules.MOST_MS))
    }

    @Test
    fun theLargeFiguresShrinkToFitThePage() {
        assertEquals(76f, hugeSize("5:00"), 0.001f)
        assertEquals(256f / 3.5f, hugeSize("7:30 am"), 0.001f)
        assertEquals(256f / 3.5f, hugeSize("0:00.00"), 0.001f)
        assertEquals(256f / 5f, hugeSize("1:02:03.01"), 0.001f)
    }

    @Test
    fun theStripNamesWhatIsDueRingingOrDueAgain() {
        assertEquals("next: 7:30 am tomorrow", caption(ClockSection.Alarms))
        assertNull(caption(ClockSection.Alarms, due = null))
        assertEquals("ringing", caption(ClockSection.Alarms, waiting = Waiting("a", 0L)))
        assertEquals("rings again at 7:40 am", caption(ClockSection.Alarms, waiting = Waiting("a", 0L, againAt = whenIs(7, 40))))
        assertEquals("ends at 2:17 pm", caption(ClockSection.Timer, timer = Timer(1L, endsAt = now.plusMinutes(10).toInstant().toEpochMilli())))
        assertEquals("held", caption(ClockSection.Timer, timer = Timer(1L, leftMs = 5L)))
        assertNull(caption(ClockSection.Timer))
        assertEquals("time is up", caption(ClockSection.Timer, waiting = Waiting(null, 0L)))
        assertNull(caption(ClockSection.Stopwatch, waiting = Waiting("a", 0L)))
    }

    @Test
    fun anAlarmAsleepBehindSomethingElseIsStillNamed() {
        val asleep = Waiting("a", 0L, againAt = whenIs(7, 40))
        // The timer waiting in front: the strip names the sleep behind it, not the timer.
        val timer = Timer(1L)
        assertEquals("rings again at 7:40 am", ClockLines.caption(ClockSection.Alarms, due, Waiting(null, 0L), timer, now, false, us, sleeping = listOf(asleep)))
        assertEquals("time is up", ClockLines.caption(ClockSection.Timer, due, Waiting(null, 0L), timer, now, false, us, sleeping = listOf(asleep)))
        // With nothing in front, the one asleep is in front itself.
        assertEquals("rings again at 7:40 am", ClockLines.caption(ClockSection.Alarms, due, asleep, timer, now, false, us))
        assertEquals("snoozed, rings again at 7:40 am · wake up", ClockLines.alarm(alarm, null, york, false, us, sleeping = listOf(asleep)))
        // An alarm asleep behind another's ring is not mistaken for the other.
        assertEquals("on · weekdays · wake up", ClockLines.alarm(alarm.copy(id = "other"), null, york, false, us, sleeping = listOf(asleep)))
    }

    @Test
    fun severalAlarmsMissedAtOnceAreNamedInOneLine() {
        assertEquals(Words("", ""), RingWords.missedMany(emptyList()))
        val one = RingWords.missed("a", alarm, "", false, us)
        assertEquals(one, RingWords.missedMany(listOf(one)))
        assertEquals(Words("2 alarms missed", "wake up · 7:30 am, 8:00 am"), RingWords.missedMany(listOf(one, Words("alarm missed", "8:00 am"))))
    }

    @Test
    fun anAlarmRowSaysOnOrOffThenItsDaysThenItsName() {
        assertEquals("on · weekdays · wake up", ClockLines.alarm(alarm, null, york, is24 = false, locale = us))
        assertEquals("off · weekdays", ClockLines.alarm(alarm.copy(on = false, name = " "), null, york, is24 = false, locale = us))
        // Ringing, or sleeping after a snooze, it says so instead: a one-time alarm is off while it rings.
        assertEquals("ringing · wake up", ClockLines.alarm(alarm, Waiting("a", 0L), york, is24 = false, locale = us))
        assertEquals("snoozed, rings again at 7:40 am · wake up", ClockLines.alarm(alarm, Waiting("a", 0L, againAt = whenIs(7, 40)), york, is24 = false, locale = us))
        assertEquals("on · weekdays · wake up", ClockLines.alarm(alarm, Waiting("another", 0L), york, is24 = false, locale = us))
    }

    @Test
    fun aLapSaysHowLongItTookAndWhereTheStopwatchStood() {
        assertEquals("0:05.00 · at 0:12.00", ClockLines.lap(Lap(2, 5_000L, 12_000L)))
    }

    @Test
    fun ringingIsNamedByTheAlarmAndGoneUnheardIsSaid() {
        assertEquals(Words("wake up", "7:30 am"), RingWords.ringing(alarm, "tea", is24 = false, locale = us))
        assertEquals(Words("7:30 am", "alarm"), RingWords.ringing(alarm.copy(name = ""), "tea", is24 = false, locale = us))
        assertEquals(Words("tea", "time is up"), RingWords.ringing(null, "tea", is24 = false, locale = us))
        assertEquals(Words("timer", "time is up"), RingWords.ringing(null, "", is24 = false, locale = us))
        assertEquals(Words("alarm missed", "wake up · 7:30 am"), RingWords.missed("a", alarm, "", is24 = false, locale = us))
        assertEquals(Words("alarm missed", "7:30 am"), RingWords.missed("a", alarm.copy(name = ""), "", is24 = false, locale = us))
        // One another app asked for has gone from the list by the time it is said.
        assertEquals(Words("alarm missed", ""), RingWords.missed("a", null, "", is24 = false, locale = us))
        assertEquals(Words("timer missed", "tea"), RingWords.missed(null, null, "tea", is24 = false, locale = us))
        assertEquals(Words("timer missed", "timer"), RingWords.missed(null, null, "", is24 = false, locale = us))
    }

    @Test
    fun theTwistHasANameForEachSectionAndTheLengthsAreOnesATimerMayHave() {
        assertEquals(ClockSection.entries.size, Tabs.size)
        assertEquals(listOf("alarms", "timer", "stopwatch"), Tabs)
        assertTrue(Lengths.contains(TimerRules.FIRST_MS))
        assertTrue(Lengths.all { it in TimerRules.LEAST_MS..TimerRules.MOST_MS })
    }
}
