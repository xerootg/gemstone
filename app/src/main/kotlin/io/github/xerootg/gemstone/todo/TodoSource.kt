package io.github.xerootg.gemstone.todo

import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate

/** One thing to do: its words, whether it is done, and the day it is due on, if it has one. */
data class TodoItem(val id: String, val listId: String, val text: String, val checked: Boolean, val due: LocalDate? = null)

/** A named list of things to do, in the order its source keeps them. */
data class TodoList(val id: String, val title: String, val items: List<TodoItem>)

/**
 * Where the calendar's to-do comes from: a service the owner signs in to, which keeps the lists
 * and is told when an item is checked or unchecked here. The calendar only reads [lists] and
 * calls [setChecked]; it never adds, edits or removes items.
 */
interface TodoSource {
    /** The source's name, as the to-do pages say where the items come from. */
    val name: String

    /** Every list, kept current by the source; empty until it has read them. */
    val lists: StateFlow<List<TodoList>>

    /** Marks [item] done or not done at the source; [lists] follows once the source has it. */
    suspend fun setChecked(item: TodoItem, checked: Boolean)

    /** The items not yet done that are due on [date], across every list, in list order. */
    fun dueOn(date: LocalDate): List<TodoItem> = Todos.dueOn(lists.value, date)
}

/** Reading to-do lists without a screen. */
object Todos {
    fun dueOn(lists: List<TodoList>, date: LocalDate): List<TodoItem> =
        lists.flatMap { list -> list.items.filter { !it.checked && it.due == date } }
}
