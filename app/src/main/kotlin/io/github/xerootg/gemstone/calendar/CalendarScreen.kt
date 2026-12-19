package io.github.xerootg.gemstone.calendar

import io.github.xerootg.gemstone.ui.GemList
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.todo.TodoList
import io.github.xerootg.gemstone.todo.TodoSource
import io.github.xerootg.gemstone.todo.Todos
import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemPivot
import io.github.xerootg.gemstone.ui.rememberPivotState
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.GemToolbar
import io.github.xerootg.gemstone.ui.ToolbarAction
import io.github.xerootg.gemstone.ui.Heading
import io.github.xerootg.gemstone.ui.Status
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** What the to-do parts say while no to-do source is set up. */
internal const val NoTodoSource = "to-do comes from vikunja: sign in to it in settings, under accounts"

/**
 * The calendar: a twist of "day", one day's events with that day's to-do under them, "agenda",
 * what is coming up day by day, "to-do", every open task from the to-do source, and "lists", the
 * owner's Google Keep notes and checklists ([openKeep] opens its sign-in). Events come from the
 * phone's calendar and open in the calendar app; the launcher never writes them. Each section can
 * open the app behind it: the calendar app (on "day", a tap on today's caption), the to-do
 * source's app, or Google Keep. The to-do source is read when the page comes to the front, never
 * in the background.
 */
@Composable
fun CalendarScreen(app: GemApp, requestAccess: () -> Unit, openKeep: () -> Unit) {
    val granted by app.calendar.granted.collectAsState()
    GemScreen("calendar", contentTop = 65f) {
        if (!granted) {
            GemList {
                item {
                    GemRow(
                        title = "allow calendar access",
                        detail = "needed to show your events here. google calendar's events come through the phone's own calendar, so nothing is signed in to",
                        detailLines = AllLines,
                        onClick = requestAccess,
                    )
                }
            }
            return@GemScreen
        }
        val now = rememberNow()
        val setting = rememberTimeSetting(now)
        val todo by app.todo.collectAsState()
        RefreshWhenShown(todo)
        // The day stepped to, as an epoch day; none while on today, so today is followed past
        // midnight while a day stepped to stays put. Kept here, as the strip's line names it.
        var picked by rememberSaveable { mutableStateOf<Long?>(null) }
        val today = dateOf(now, setting)
        val day = picked?.let(LocalDate::ofEpochDay) ?: today
        val step = { by: Long -> picked = day.plusDays(by).takeIf { it != today }?.toEpochDay() }
        val tabs = listOf("day", "agenda", "to-do", "lists")
        val pivot = rememberPivotState { tabs.size }
        // The day section's subject goes in the strip's line. A tap takes a day stepped to back
        // to today, and on today opens the calendar app, while there is one.
        val onDay = pivot.section == DaySectionIndex
        val hasApp = rememberHasCalendarApp(app.calendar)
        val backToToday = day != today
        GemPivot(
            tabs,
            caption = if (onDay) CalendarDays.caption(day, today, setting.locale) else null,
            onCaption = when {
                !onDay -> null
                backToToday -> ({ picked = null })
                hasApp != false -> app.calendar::openApp
                else -> null
            },
            captionLabel = if (backToToday) "go to today" else "open calendar",
            pivot = pivot,
        ) { page ->
            when (page) {
                DaySectionIndex -> DaySection(app, setting, now, day, step, todo)
                1 -> AgendaSection(app, setting, now)
                2 -> TodoSection(todo, setting, now)
                else -> KeepSection(app, shown = pivot.settledSection == page, openKeep = openKeep)
            }
        }
    }
}

/**
 * Every section's list, in the list frame. [modifier] can add to it, such as a pull down past its
 * top; a section that holds a text box is a [form].
 */
@Composable
internal fun SectionList(modifier: Modifier = Modifier, form: Boolean = false, content: LazyListScope.() -> Unit) =
    GemList(modifier, form = form, content = content)

/** Where the day section stands among the calendar's sections. */
private const val DaySectionIndex = 0

/**
 * One [day]'s toolbar (the day before, a new event, the day after, each through [step]), its
 * events with where now stands among today's, and the to-do due that day.
 */
@Composable
private fun DaySection(app: GemApp, setting: TimeSetting, now: Long, day: LocalDate, step: (Long) -> Unit, todoSource: TodoSource?) {
    val today = dateOf(now, setting)
    val (from, to) = remember(day, setting.zone) { readSpan(day, day.plusDays(1), setting.zone) }
    val window = rememberEvents(app.calendar, from, to)
    val plan = remember(window, day, setting.zone) { window?.let { CalendarDays.plan(it.events, day, setting.zone) } }
    val hasApp = rememberHasCalendarApp(app.calendar)
    val todo by produceState(emptyList<TodoList>(), todoSource) {
        todoSource?.lists?.collect { value = it } ?: run { value = emptyList() }
    }
    val todoLine by produceState<String?>(null, todoSource) {
        todoSource?.line?.collect { value = it } ?: run { value = null }
    }
    // Ticks belong to the day they were made on, so a task ticked today does not follow to tomorrow.
    val ticked = rememberTicked(day)
    val scope = rememberCoroutineScope()
    val due = remember(todo, day, today, setting.zone, ticked.items) {
        ticked.keep(Todos.dueOn(todo, day, today, setting.zone), todo.flatMap { it.items })
    }
    SectionList {
        item(key = "toolbar") {
            GemToolbar(
                listOf(
                    ToolbarAction(GemIcon.Back, "previous day") { step(-1) },
                    ToolbarAction(
                        GemIcon.Add,
                        "new event",
                        enabled = hasApp != false,
                        why = NoCalendarApp,
                    ) { app.calendar.add(CalendarDays.newEventStart(day, now, setting.zone)) },
                    ToolbarAction(GemIcon.Forward, "next day") { step(1) },
                ),
            )
        }
        if (plan == null) return@SectionList
        if (plan.isEmpty) item(key = "empty") { Status(if (day == today) "nothing on your calendars today" else "nothing on your calendars this day") }
        for (event in plan.allDay) {
            item(key = "band" + event.event.key) { EventRow(event, setting) { app.calendar.open(event.event) } }
        }
        // Today shows where now stands among the timed events, once the day has any.
        val nowAt = if (day == today && plan.timed.isNotEmpty()) CalendarDays.nowIndex(plan.timed, now) else -1
        for ((index, event) in plan.timed.withIndex()) {
            if (index == nowAt) item(key = "now") { NowLine(now, setting) }
            item(key = event.event.key) { EventRow(event, setting) { app.calendar.open(event.event) } }
        }
        if (nowAt == plan.timed.size) item(key = "now") { NowLine(now, setting) }
        item(key = "todo heading") { Heading("to-do") }
        if (todoSource != null) todoLine?.let { line -> item(key = "todo line") { Status(line) } }
        when {
            todoSource == null -> item(key = "todo none") { Status(NoTodoSource) }
            due.isEmpty() -> item(key = "todo empty") { Status(if (day == today) "nothing due today" else "nothing due this day") }
            else -> for (entry in due) item(key = "todo/" + entry.id) { TaskRow(todoSource, entry, setting, day, today, ticked, scope) }
        }
    }
}

/** How many weeks the agenda reads at a time, and the furthest ahead it goes. */
private const val AgendaWeeks = 4
private const val AgendaMostWeeks = 52

@Composable
private fun AgendaSection(app: GemApp, setting: TimeSetting, now: Long) {
    var weeks by rememberSaveable { mutableIntStateOf(AgendaWeeks) }
    val today = dateOf(now, setting)
    val (from, to) = remember(today, weeks, setting.zone) { readSpan(today, today.plusWeeks(weeks.toLong()), setting.zone) }
    val window = rememberEvents(app.calendar, from, to)
    val days = remember(window, today, now, setting.zone) {
        // As many days as the span read covers, which may still be the shorter one before it.
        window?.let { CalendarDays.agenda(it.events, today, spanDays(today, it.to, setting), setting.zone, now) }
    }
    val complete = window != null && window.to == to
    val state = rememberLazyListState()
    // Near the foot of what is read, the next weeks are read, until a year ahead.
    val nearEnd by remember {
        derivedStateOf {
            val info = state.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 4
        }
    }
    LaunchedEffect(nearEnd, complete, weeks) {
        if (nearEnd && complete && weeks < AgendaMostWeeks) weeks = minOf(weeks + AgendaWeeks, AgendaMostWeeks)
    }
    val hasApp = rememberHasCalendarApp(app.calendar)
    GemList(state = state) {
        item(key = "toolbar") { GemToolbar(listOf(openCalendarAction(app, hasApp))) }
        for (plan in days.orEmpty()) {
            item(key = "day" + plan.date) {
                Heading(CalendarDays.heading(plan.date, today, setting.locale))
            }
            for (event in plan.allDay + plan.timed) {
                item(key = "${plan.date}/${event.event.key}") { EventRow(event, setting) { app.calendar.open(event.event) } }
            }
        }
        when {
            !complete || (weeks < AgendaMostWeeks && days.isNullOrEmpty()) -> item(key = "loading") { Status("loading", busy = true) }
            days.isNullOrEmpty() -> item(key = "empty") { Status("nothing on your calendars in the next year") }
        }
    }
}

/** Opens the calendar app; greyed, with the reason, once it is known there is none. */
internal fun openCalendarAction(app: GemApp, hasApp: Boolean?) = ToolbarAction(
    GemIcon.Open,
    "open calendar",
    enabled = hasApp != false,
    why = NoCalendarApp,
) { app.calendar.openApp() }

/** Why the calendar's buttons that hand over to the calendar app are greyed. */
internal const val NoCalendarApp = "no calendar app is installed, so events cannot be opened or added"

/** The days a span read by [readSpan] from [today] covers, up to its end at [to]: the day it reads past the last is left off. */
private fun spanDays(today: LocalDate, to: Long, setting: TimeSetting): Int =
    (ChronoUnit.DAYS.between(today, dateOf(to, setting)) - 1).toInt().coerceAtLeast(0)
