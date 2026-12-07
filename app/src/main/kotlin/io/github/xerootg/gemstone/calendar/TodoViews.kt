package io.github.xerootg.gemstone.calendar

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.xerootg.gemstone.motion.gemItem
import io.github.xerootg.gemstone.music.EmptyLine
import io.github.xerootg.gemstone.music.ListHeading
import io.github.xerootg.gemstone.music.LoadingLine
import io.github.xerootg.gemstone.settings.SettingRow
import io.github.xerootg.gemstone.todo.TodoItem
import io.github.xerootg.gemstone.todo.TodoSource
import io.github.xerootg.gemstone.todo.TodoWhen
import io.github.xerootg.gemstone.todo.Todos
import io.github.xerootg.gemstone.ui.EntryKind
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemTextBox
import io.github.xerootg.gemstone.ui.GemWideButton
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.rememberPullDown
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Reads [todo] again when the page showing it opens, and each time the launcher comes back to the
 * front with it open; a read made moments ago is not repeated. Nothing reads while it is not shown.
 */
@Composable
internal fun RefreshWhenShown(todo: TodoSource?) {
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose {}
    }
    LaunchedEffect(todo, resumes) { todo?.refresh(manual = false) }
}

/**
 * The items tapped in one view, ticked or unticked: they stay in it, a done one dimmed, so a tick
 * can be taken back with another tap, and a change the source turns down shows as the source puts
 * it back, even once the source has dropped them as done. Leaving the view lets them go.
 */
@Stable
internal class Ticked {
    var items by mutableStateOf(emptyMap<String, TodoItem>())
        private set

    /** [item] as just tapped. */
    fun add(item: TodoItem) {
        items = items + (item.id to item)
    }

    /**
     * [shown] with the items tapped here that it leaves out, as [all] (every item the source
     * holds) has them now, or as last tapped where the source no longer holds them.
     */
    fun keep(shown: List<TodoItem>, all: List<TodoItem>): List<TodoItem> {
        val there = shown.mapTo(HashSet()) { it.id }
        val now = all.associateBy { it.id }
        return shown + items.values.filter { it.id !in there }.map { now[it.id] ?: it }
    }
}

/** A [Ticked] for one view; a change of [keys] (the day shown) starts a new one. */
@Composable
internal fun rememberTicked(vararg keys: Any?): Ticked = remember(*keys) { Ticked() }

/**
 * The to-do section: a line about the source when something stands in the way, adding a task,
 * then every open task grouped as the source's own overview groups them (overdue, today, each
 * later day, then without a due date). Pulled down past its top, it reads the source again.
 */
@Composable
internal fun TodoSection(todo: TodoSource?, setting: TimeSetting, now: Long) {
    if (todo == null) {
        EmptyLine(NoTodoSource)
        return
    }
    val scope = rememberCoroutineScope()
    val lists by todo.lists.collectAsState()
    val line by todo.line.collectAsState()
    val reading by todo.reading.collectAsState()
    val ticked = rememberTicked()
    val adding = rememberSaveable(saver = Adding.Saver) { Adding("", false) }
    val today = dateOf(now, setting)
    // Done tasks the source still holds show only where they were ticked in this view.
    val groups = remember(lists, ticked.items, today, setting.zone) {
        val all = lists.flatMap { it.items }
        Todos.grouped(ticked.keep(all.filter { !it.checked }, all), today, setting.zone)
    }
    val pull = rememberPullDown { scope.launch { todo.refresh(manual = true) } }
    SectionList(top = 0f, modifier = Modifier.nestedScroll(pull)) {
        // Every part takes the next arrival slot, so the section comes in as one move.
        var slot = 0
        line?.let { text ->
            val lineSlot = slot++
            item(key = "line") { EmptyLine(text, Modifier.gemItem(lineSlot)) }
        }
        val addSlot = slot
        slot += QUICK_ADD_SLOTS
        item(key = "add") { Column { QuickAdd(todo, adding, scope, line, addSlot) } }
        if (groups.isEmpty()) {
            val emptySlot = slot++
            item(key = "empty") {
                if (reading) LoadingLine(Modifier.gemItem(emptySlot)) else EmptyLine("nothing to do in ${todo.name}", Modifier.gemItem(emptySlot))
            }
        }
        for (group in groups) {
            val headingSlot = slot++
            val heading = when (group.kind) {
                TodoWhen.Overdue -> "overdue"
                TodoWhen.Today -> "today"
                TodoWhen.Upcoming -> CalendarDays.heading(group.date!!, today, setting.locale)
                TodoWhen.Undated -> "no due date"
            }
            item(key = "group/${group.kind}/${group.date}") {
                Box(Modifier.gemItem(headingSlot).semantics { heading() }) { ListHeading(heading) }
            }
            for (entry in group.items) {
                val rowSlot = slot++
                item(key = "task/" + entry.id) {
                    TaskRow(todo, entry, setting, if (group.kind == TodoWhen.Overdue) null else group.date, today, ticked, scope, Modifier.gemItem(rowSlot))
                }
            }
        }
    }
}

/**
 * A task being written, held by the section rather than its row, so an add on its way still
 * clears the box and says how it went when the row has scrolled out of the list meanwhile.
 */
@Stable
private class Adding(text: String, dueToday: Boolean) {
    var text by mutableStateOf(text)
    var dueToday by mutableStateOf(dueToday)
    var busy by mutableStateOf(false)
        private set
    var said by mutableStateOf<String?>(null)

    fun add(todo: TodoSource, scope: CoroutineScope) {
        busy = true
        said = null
        val typed = text
        scope.launch {
            said = todo.add(typed, dueToday)
            busy = false
            if (said == null) {
                // Words typed while it was on its way are a next task, and stay.
                if (text == typed) text = ""
                dueToday = false
            }
        }
    }

    companion object {
        val Saver = listSaver<Adding, Any>({ listOf(it.text, it.dueToday) }) { Adding(it[0] as String, it[1] as Boolean) }
    }
}

/**
 * Adding a task: its words, whether it is due today, and add, sent from [scope]. The button stays
 * in place, greyed, with the reason under it while the source cannot take one, unless the section
 * already says the same in its [line]. Its parts arrive in the [QUICK_ADD_SLOTS] slots from [first].
 */
@Composable
private fun QuickAdd(todo: TodoSource, adding: Adding, scope: CoroutineScope, line: String?, first: Int) {
    val blocked by todo.addBlocked.collectAsState()
    GemTextBox(adding.text, { adding.text = it; adding.said = null }, "new task", Modifier.gemItem(first), kind = EntryKind.Label)
    SettingRow("due today", Modifier.gemItem(first + 1), selected = adding.dueToday, checkbox = true) { adding.dueToday = !adding.dueToday }
    GemWideButton(
        GemIcon.Add,
        if (adding.busy) "adding…" else "add",
        Modifier.gemItem(first + 2),
        enabled = !adding.busy && blocked == null && adding.text.isNotBlank(),
    ) { adding.add(todo, scope) }
    (blocked?.takeIf { it != line } ?: adding.said)?.let { EmptyLine(it, Modifier.gemItem(first + 3)) }
    Spacer(Modifier.height(gemUnits(16f)))
}

private const val QUICK_ADD_SLOTS = 4

/**
 * One task. A tap ticks it done or takes the tick back, sent from [scope] (the list's, so a row
 * scrolled away meanwhile does not cut it short); a done one is dimmed, its line saying so,
 * as nothing here draws boxes or ticks, and a screen reader hears it as a check box. Held, or
 * through a screen reader's actions, it opens the task's own page in the browser. Under its
 * title: its list, when it is due (the day too when it is not [day]'s), how pressing it is when
 * that is high, in the accent, and its labels.
 */
@Composable
internal fun TaskRow(todo: TodoSource, item: TodoItem, setting: TimeSetting, day: LocalDate?, today: LocalDate, ticked: Ticked, scope: CoroutineScope, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val page = todo.pageOf(item)
    val open = page?.let { { openPage(context, it) } }
    GemRow(
        title = item.text.ifBlank { "(no title)" },
        modifier = modifier.semantics {
            role = Role.Checkbox
            toggleableState = ToggleableState(item.checked)
            if (open != null) customActions = listOf(CustomAccessibilityAction("open in ${todo.name}") { open(); true })
        },
        detail = if (item.checked) "done" else taskDetail(item, setting, day, today, palette.accent),
        titleColor = if (item.checked) palette.dim else palette.text,
        onLongClick = open,
    ) {
        val checked = !item.checked
        ticked.add(item.copy(checked = checked))
        scope.launch { todo.setChecked(item, checked) }
    }
}

/** What a task row says under its title; see [TaskRow]. */
internal fun taskDetail(item: TodoItem, setting: TimeSetting, day: LocalDate?, today: LocalDate, accent: Color): AnnotatedString = buildAnnotatedString {
    val due = item.dueMillis?.let { millis ->
        val date = Todos.dateOf(item, setting.zone)!!
        val time = CalendarDays.clock(millis, setting)
        if (date == day) time else "${CalendarDays.relative(date, today)}, $time"
    }
    val parts = listOfNotNull(item.listName.takeIf { it.isNotBlank() }, due)
    append(parts.joinToString(" · "))
    priorityWord(item.priority)?.let { word ->
        if (parts.isNotEmpty()) append(" · ")
        withStyle(SpanStyle(color = accent)) { append(word) }
    }
    if (item.labels.isNotEmpty()) {
        if (length > 0) append(" · ")
        append(item.labels.joinToString(", "))
    }
}

/** The word for a high priority; the lower ones are not shown, so the row stays quiet. */
private fun priorityWord(priority: Int): String? = when {
    priority >= 5 -> "do now"
    priority == 4 -> "urgent"
    priority == 3 -> "high"
    else -> null
}

private fun openPage(context: Context, address: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, address.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Log.w("TodoViews", "no browser to open a task in")
    }
}

/**
 * The tasks still to do today, overdue ones first, for home: read when home shows them, never in
 * the background. Empty without a to-do source.
 */
@Composable
internal fun rememberTodayTasks(todo: TodoSource?, now: Long, setting: TimeSetting): List<TodoItem> {
    RefreshWhenShown(todo)
    val lists = todo?.lists?.collectAsState()?.value ?: return emptyList()
    val today = dateOf(now, setting)
    return remember(lists, today, setting.zone) { Todos.dueOn(lists, today, today, setting.zone) }
}

/** A task on home: its title, list and when it is due; a tap opens the calendar, where it can be ticked. */
@Composable
internal fun TodayTaskRow(item: TodoItem, setting: TimeSetting, today: LocalDate, onClick: () -> Unit) {
    GemRow(
        title = item.text.ifBlank { "(no title)" },
        detail = taskDetail(item, setting, today, today, LocalPalette.current.accent),
        clickLabel = "open the calendar",
        onClick = onClick,
    )
}
