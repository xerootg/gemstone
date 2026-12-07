package io.github.xerootg.gemstone.todo

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class TodosTest {
    private val today = LocalDate.of(2026, 12, 7)

    @Test
    fun dueOnADayIsWhatIsNotDoneThatDayAcrossListsInListOrder() {
        val home = TodoList(
            "home",
            "home",
            listOf(
                TodoItem("1", "home", "bins", checked = false, due = today),
                TodoItem("2", "home", "post", checked = true, due = today),
                TodoItem("3", "home", "plants", checked = false, due = today.plusDays(1)),
                TodoItem("4", "home", "someday", checked = false),
            ),
        )
        val work = TodoList("work", "work", listOf(TodoItem("5", "work", "report", checked = false, due = today)))
        assertEquals(listOf("bins", "report"), Todos.dueOn(listOf(home, work), today).map { it.text })
        assertEquals(listOf("plants"), Todos.dueOn(listOf(home, work), today.plusDays(1)).map { it.text })
        assertEquals(emptyList<TodoItem>(), Todos.dueOn(emptyList(), today))
    }
}
