package io.github.xerootg.gemstone.todo

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class TodosTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val today = LocalDate.of(2026, 12, 7)

    private fun at(date: LocalDate, hour: Int, minute: Int = 0, zone: ZoneId = this.zone) =
        date.atTime(LocalTime.of(hour, minute)).atZone(zone).toInstant().toEpochMilli()

    private fun item(id: String, due: Long?, checked: Boolean = false, priority: Int = 0, list: String = "home") =
        TodoItem(id, list, "task $id", checked, due, priority = priority)

    @Test
    fun dueOnADayIsWhatIsNotDoneThatDayAcrossListsSoonestFirst() {
        val home = TodoList(
            "home",
            "home",
            listOf(
                item("1", at(today, 18)),
                item("2", at(today, 9), checked = true),
                item("3", at(today.plusDays(1), 9)),
                item("4", null),
            ),
        )
        val work = TodoList("work", "work", listOf(item("5", at(today, 8), list = "work")))
        assertEquals(listOf("5", "1"), Todos.dueOn(listOf(home, work), today, today, zone).map { it.id })
        assertEquals(listOf("3"), Todos.dueOn(listOf(home, work), today.plusDays(1), today, zone).map { it.id })
        assertEquals(emptyList<TodoItem>(), Todos.dueOn(emptyList(), today, today, zone))
    }

    @Test
    fun todayAlsoHoldsWhatIsOverdueButAnotherDayDoesNot() {
        val list = TodoList("home", "home", listOf(item("late", at(today.minusDays(3), 10)), item("now", at(today, 10))))
        assertEquals(listOf("late", "now"), Todos.dueOn(listOf(list), today, today, zone).map { it.id })
        assertEquals(listOf("late"), Todos.dueOn(listOf(list), today.minusDays(3), today, zone).map { it.id })
        assertEquals(emptyList<String>(), Todos.dueOn(listOf(list), today.plusDays(1), today, zone).map { it.id })
    }

    @Test
    fun groupsAreOverdueTodayEachLaterDayThenUndatedInThatOrder() {
        val items = listOf(
            item("none-low", null, priority = 1),
            item("next-week", at(today.plusDays(7), 9)),
            item("tomorrow-late", at(today.plusDays(1), 20)),
            item("tomorrow-early", at(today.plusDays(1), 8)),
            item("today", at(today, 23, 59)),
            item("today-urgent", at(today, 23, 59), priority = 4),
            item("yesterday", at(today.minusDays(1), 12)),
            item("last-week", at(today.minusDays(7), 12)),
            item("none-high", null, priority = 3),
        )
        val groups = Todos.grouped(items, today, zone)
        assertEquals(
            listOf(TodoWhen.Overdue, TodoWhen.Today, TodoWhen.Upcoming, TodoWhen.Upcoming, TodoWhen.Undated),
            groups.map { it.kind },
        )
        assertEquals(listOf(null, today, today.plusDays(1), today.plusDays(7), null), groups.map { it.date })
        assertEquals(
            listOf(
                listOf("last-week", "yesterday"),
                listOf("today-urgent", "today"),
                listOf("tomorrow-early", "tomorrow-late"),
                listOf("next-week"),
                listOf("none-high", "none-low"),
            ),
            groups.map { group -> group.items.map { it.id } },
        )
    }

    @Test
    fun aTaskIsGroupedByTheDayItFallsOnInThePhonesZone() {
        // Due at 06:00 UTC on the 8th: still the 7th in Los Angeles, already the 8th in Berlin.
        val due = at(today.plusDays(1), 6, zone = ZoneId.of("UTC"))
        val task = listOf(item("x", due))
        assertEquals(TodoWhen.Today, Todos.grouped(task, today, zone).single().kind)
        val berlin = Todos.grouped(task, today, ZoneId.of("Europe/Berlin")).single()
        assertEquals(TodoWhen.Upcoming, berlin.kind)
        assertEquals(today.plusDays(1), berlin.date)
    }

    @Test
    fun nothingGivesNoGroups() {
        assertEquals(emptyList<TodoGroup>(), Todos.grouped(emptyList(), today, zone))
    }
}
