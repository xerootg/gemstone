package io.github.xerootg.gemstone.clock

import io.github.xerootg.gemstone.backup.MapFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the clock keeps, read again as it was saved, and what happens to what cannot be read. */
class ClockStoreTest {
    private val settings = MapFile()
    private val state = MapFile()

    private fun store() = ClockStore(settings, state)

    @Test
    fun withNothingSavedThereIsNoAlarmAFiveMinuteTimerAndNoStopwatch() {
        val store = store()
        assertEquals(emptyList<Alarm>(), store.alarms.value)
        assertFalse(store.unreadable.value)
        assertEquals(Timer(TimerRules.FIRST_MS), store.timer.value)
        assertEquals(Stopwatch(), store.stopwatch.value)
        assertNull(store.waiting.value)
        assertTrue(store.sleepers.value.isEmpty())
        assertTrue(store.due.value.isEmpty())
    }

    @Test
    fun whatIsKeptIsReadAgainAndKeepsApartWhatBelongsToThisPhone() {
        val store = store()
        store.keep(listOf(Alarm("a", 450, setOf(1))))
        store.keep(Timer(90_000L, "tea", endsAt = 10L))
        store.keep(Stopwatch(5L, 10L, 20L, 3, listOf(5L)))
        store.waiting(Waiting("a", 1L, againAt = 2L))
        store.sleepers(listOf(Waiting("b", 4L, againAt = 5L)))
        store.due(listOf(Planned("a", 3L)))

        val again = store()
        assertEquals(listOf(Alarm("a", 450, setOf(1))), again.alarms.value)
        assertEquals(Timer(90_000L, "tea", endsAt = 10L), again.timer.value)
        assertEquals(Stopwatch(5L, 10L, 20L, 3, listOf(5L)), again.stopwatch.value)
        assertEquals(Waiting("a", 1L, againAt = 2L), again.waiting.value)
        assertEquals(listOf(Waiting("b", 4L, againAt = 5L)), again.sleepers.value)
        assertEquals(listOf(Planned("a", 3L)), again.due.value)
        // The alarms, the timer and the stopwatch go with the launcher's settings; what waits for
        // the owner and what Android was asked to ring stay in a file of their own.
        assertEquals(setOf(ClockStore.KEY_ALARMS, ClockStore.KEY_TIMER, ClockStore.KEY_STOPWATCH), settings.map.keys)
        assertEquals(setOf(ClockStore.KEY_WAITING, ClockStore.KEY_SLEEPERS, ClockStore.KEY_DUE), state.map.keys)
        assertFalse(again.unreadable.value)
    }

    @Test
    fun clearedWaitingAndDueAreNotKept() {
        val store = store()
        store.waiting(Waiting("a", 1L))
        store.sleepers(listOf(Waiting("b", 1L, againAt = 2L)))
        store.due(listOf(Planned("a", 3L)))
        store.waiting(null)
        store.sleepers(emptyList())
        store.due(emptyList())
        assertNull(store().waiting.value)
        assertTrue(store().sleepers.value.isEmpty())
        assertTrue(store().due.value.isEmpty())
        assertTrue(state.map.isEmpty())
    }

    @Test
    fun alarmsThatCannotBeReadSaySoAndAreLeftAloneUntilOneIsSaved() {
        val saved = """[{"id":"a","minuteOfDay":450,"from":"a later version"}]"""
        settings.put(ClockStore.KEY_ALARMS, saved.replace("450", "\"x\""))
        val store = store()
        assertTrue(store.unreadable.value)
        assertEquals(emptyList<Alarm>(), store.alarms.value)
        // A change to the timer or the stopwatch writes over neither.
        store.keep(Timer(90_000L))
        assertTrue(store.unreadable.value)
        assertEquals(saved.replace("450", "\"x\""), settings.get(ClockStore.KEY_ALARMS))
        // Read again, they are still not to be read; saved over, they are.
        settings.put(ClockStore.KEY_ALARMS, saved)
        store.reload()
        assertFalse(store.unreadable.value)
        assertEquals(listOf(Alarm("a", 450)), store.alarms.value)
        settings.put(ClockStore.KEY_ALARMS, "{")
        store().let { fresh ->
            assertTrue(fresh.unreadable.value)
            fresh.keep(emptyList())
            assertFalse(fresh.unreadable.value)
        }
    }

    @Test
    fun alarmsFromAnotherShapeAreReadAsOnesThisVersionKeeps() {
        settings.put(ClockStore.KEY_ALARMS, """[{"id":"a","minuteOfDay":1500,"days":[9,2]},{"id":"a","minuteOfDay":60},{"id":"b","minuteOfDay":450,"sound":null,"vibrate":false}]""")
        val store = store()
        assertFalse(store.unreadable.value)
        // One saved twice under an id reads once, the first.
        assertEquals(listOf(Alarm("a", AlarmRules.LAST_MINUTE, setOf(2)), Alarm("b", 450, vibrate = false)), store.alarms.value)
    }

    @Test
    fun aTimerOrAStopwatchThatCannotBeReadReadsAsIfThereWereNone() {
        settings.put(ClockStore.KEY_TIMER, "{")
        settings.put(ClockStore.KEY_STOPWATCH, "[]")
        val store = store()
        assertFalse(store.unreadable.value)
        assertEquals(Timer(TimerRules.FIRST_MS), store.timer.value)
        assertEquals(Stopwatch(), store.stopwatch.value)
    }
}
