package io.github.xerootg.gemstone.todo

import io.github.xerootg.gemstone.calendar.AppHandoff
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * One thing to do: its words, whether it is done, the instant it is due if it has one
 * ([dueMillis], milliseconds since the epoch), the name of the list it is on, how pressing it is
 * ([priority], 0 for not set, then 1 low up to 5 for "do now") and the labels on it.
 */
@Serializable
data class TodoItem(
    val id: String,
    val listId: String,
    val text: String,
    val checked: Boolean,
    val dueMillis: Long? = null,
    val listName: String = "",
    val priority: Int = 0,
    val labels: List<String> = emptyList(),
)

/** A named list of things to do, in the order its source keeps them. */
@Serializable
data class TodoList(val id: String, val title: String, val items: List<TodoItem>)

/**
 * Where the calendar's to-do comes from: a service the owner signs in to, which keeps the lists.
 * Nothing is read in the background: a page that shows the lists asks for them with [refresh]
 * while it is in front, and the source keeps the last ones read until then.
 */
interface TodoSource {
    /** The source's name, as the to-do pages say where the items come from. */
    val name: String

    /** Every list, kept current by the source; empty until it has read them. */
    val lists: StateFlow<List<TodoList>>

    /** One line saying what stands in the way (offline, signed out, a change that failed); null while all is well. */
    val line: StateFlow<String?>

    /** Whether a read is under way. */
    val reading: StateFlow<Boolean>

    /** Why a new item cannot be added now, or null when it can. */
    val addBlocked: StateFlow<String?>

    /**
     * Reads the lists again: when a page showing them comes to the front, which skips a read made
     * moments ago, or when the owner asks ([manual]), which never does.
     */
    suspend fun refresh(manual: Boolean)

    /**
     * Marks [item] done or not done. [lists] shows the change at once; if the source does not take
     * it, the item goes back as it was and [line] says so.
     */
    suspend fun setChecked(item: TodoItem, checked: Boolean)

    /** Adds an item called [text], due today when [dueToday]; null once added, or the line saying why not. */
    suspend fun add(text: String, dueToday: Boolean): String?

    /** The address of [item]'s own page at the source, to open in the browser; null when it has none. */
    fun pageOf(item: TodoItem): String?

    /** The source's own app, or its web page where the app is not installed, for the pages' open buttons. */
    fun app(): AppHandoff
}

/** Where an item stands against today: past its day, due today, due on a later day, or without a due date. */
enum class TodoWhen { Overdue, Today, Upcoming, Undated }

/** Items that stand alike against today; upcoming ones are grouped by the [date] they are due. */
data class TodoGroup(val kind: TodoWhen, val date: LocalDate?, val items: List<TodoItem>)

/** Reading to-do lists without a screen. */
object Todos {
    /** The day [item] is due on in [zone], or null without a due date. */
    fun dateOf(item: TodoItem, zone: ZoneId): LocalDate? = item.dueMillis?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }

    /**
     * The items in [lists] not yet done that are due on [date], across every list, soonest first.
     * On [today], those whose day has passed come first, as they are still to do.
     */
    fun dueOn(lists: List<TodoList>, date: LocalDate, today: LocalDate, zone: ZoneId): List<TodoItem> =
        lists.flatMap { it.items }.filter { item ->
            val day = dateOf(item, zone) ?: return@filter false
            !item.checked && (day == date || (date == today && day < today))
        }.sortedWith(Soonest)

    /**
     * [items] in the groups a to-do service's own overview uses: overdue (due on a day before
     * [today]), today, each later day in turn, then those without a due date. Within a group the
     * soonest come first, the more pressing first among those due alike; items without a due
     * date go by how pressing they are.
     */
    fun grouped(items: List<TodoItem>, today: LocalDate, zone: ZoneId): List<TodoGroup> {
        val byWhen = items.groupBy { item ->
            val day = dateOf(item, zone)
            when {
                day == null -> TodoWhen.Undated
                day < today -> TodoWhen.Overdue
                day == today -> TodoWhen.Today
                else -> TodoWhen.Upcoming
            }
        }
        val groups = ArrayList<TodoGroup>()
        byWhen[TodoWhen.Overdue]?.let { groups += TodoGroup(TodoWhen.Overdue, null, it.sortedWith(Soonest)) }
        byWhen[TodoWhen.Today]?.let { groups += TodoGroup(TodoWhen.Today, today, it.sortedWith(Soonest)) }
        byWhen[TodoWhen.Upcoming].orEmpty().groupBy { dateOf(it, zone)!! }.toSortedMap().forEach { (date, list) ->
            groups += TodoGroup(TodoWhen.Upcoming, date, list.sortedWith(Soonest))
        }
        byWhen[TodoWhen.Undated]?.let { list ->
            groups += TodoGroup(TodoWhen.Undated, null, list.sortedWith(compareByDescending<TodoItem> { it.priority }.thenBy { it.text.lowercase() }))
        }
        return groups
    }

    private val Soonest = compareBy<TodoItem> { it.dueMillis ?: Long.MAX_VALUE }.thenByDescending { it.priority }.thenBy { it.text.lowercase() }
}
