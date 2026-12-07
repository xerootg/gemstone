package io.github.xerootg.gemstone.calendar

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.motion.gemHold
import io.github.xerootg.gemstone.motion.gemItem
import io.github.xerootg.gemstone.motion.rememberHold
import io.github.xerootg.gemstone.music.EmptyLine
import io.github.xerootg.gemstone.music.ListHeading
import io.github.xerootg.gemstone.music.LoadingLine
import io.github.xerootg.gemstone.todo.TodoList
import io.github.xerootg.gemstone.todo.TodoSource
import io.github.xerootg.gemstone.todo.Todos
import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemPivot
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.GemToolbar
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.RowText
import io.github.xerootg.gemstone.ui.RunOut
import io.github.xerootg.gemstone.ui.ToolbarAction
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.hangFrom
import io.github.xerootg.gemstone.ui.listFoot
import io.github.xerootg.gemstone.ui.scrollBar
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** What the to-do parts say while no to-do source is set up. */
internal const val NoTodoSource = "to-do comes from vikunja: sign in to it in settings, under accounts"

/**
 * The calendar: a twist of "day", one day's events with that day's to-do under them, "agenda",
 * what is coming up day by day, "to-do", every open task from the to-do source, and "lists", the
 * owner's Google Keep notes and checklists ([openKeep] opens its sign-in). Events come from the
 * phone's calendar and open in the calendar app; the launcher never writes them. The to-do source
 * is read when the page comes to the front, never in the background.
 */
@Composable
fun CalendarScreen(app: GemApp, requestAccess: () -> Unit, openKeep: () -> Unit) {
    val granted by app.calendar.granted.collectAsState()
    GemScreen("calendar", contentTop = 65f) {
        if (!granted) {
            GemRow(
                title = "allow calendar access",
                detail = "needed to show your events here. google calendar's events come through the phone's own calendar, so nothing is signed in to",
                detailLines = AllLines,
                modifier = Modifier.gemItem(0),
                onClick = requestAccess,
            )
            return@GemScreen
        }
        val now = rememberNow()
        val setting = rememberTimeSetting(now)
        val todo by app.todo.collectAsState()
        RefreshWhenShown(todo)
        val tabs = listOf("day", "agenda", "to-do", "lists")
        val pager = rememberPagerState { tabs.size }
        GemPivot(tabs, pager = pager) { page ->
            when (page) {
                0 -> DaySection(app, setting, now, todo)
                1 -> AgendaSection(app, setting, now)
                2 -> TodoSection(todo, setting, now)
                else -> KeepSection(app, shown = pager.settledPage == page, openKeep = openKeep)
            }
        }
    }
}

/**
 * Every section's list: a scroll bar, and room at the foot to scroll clear of the bottom edge.
 * [modifier] can add to it, such as a pull down past its top.
 */
@Composable
internal fun SectionList(top: Float, modifier: Modifier = Modifier, content: LazyListScope.() -> Unit) {
    val state = rememberLazyListState()
    LazyColumn(
        modifier.fillMaxSize().scrollBar(state),
        state,
        contentPadding = PaddingValues(top = gemUnits(top), bottom = listFoot() + gemUnits(RunOut)),
        content = content,
    )
}

// The date heading's block, and where its date and the line under it hang in it, in units: the
// title and second line of an item page, so the toolbar under them stands as far below as it
// does there, and the list under the toolbar as far below that.
private const val DateBlock = 66f
private const val DateTop = 4f
private const val DateLineTop = 26f

@Composable
private fun DaySection(app: GemApp, setting: TimeSetting, now: Long, todoSource: TodoSource?) {
    // The day stepped to, as an epoch day; none while on today, so today is followed past
    // midnight while a day stepped to stays put.
    var picked by rememberSaveable { mutableStateOf<Long?>(null) }
    val today = dateOf(now, setting)
    val day = picked?.let(LocalDate::ofEpochDay) ?: today
    val step = { by: Long -> picked = day.plusDays(by).takeIf { it != today }?.toEpochDay() }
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
    SectionList(top = 0f) {
        item(key = "date") { DateHeading(day, today, setting, Modifier.gemItem(1)) { picked = null } }
        item(key = "toolbar") {
            GemToolbar(
                listOf(
                    ToolbarAction(GemIcon.Back, "previous day") { step(-1) },
                    ToolbarAction(GemIcon.Add, "new event", enabled = hasApp != false) { app.calendar.add(CalendarDays.newEventStart(day, now, setting.zone)) },
                    ToolbarAction(GemIcon.Forward, "next day") { step(1) },
                ),
                Modifier.gemItem(2),
            )
        }
        if (hasApp == false) item(key = "no app") { EmptyLine("no calendar app is installed, so events cannot be opened or added", Modifier.padding(bottom = gemUnits(16f))) }
        if (plan == null) return@SectionList
        if (plan.isEmpty) item(key = "empty") { EmptyLine(if (day == today) "nothing on your calendars today" else "nothing on your calendars this day") }
        for (event in plan.allDay) {
            item(key = "band" + event.event.key) { EventRow(event, setting, Modifier.gemItem(3)) { app.calendar.open(event.event) } }
        }
        // Today shows where now stands among the timed events, once the day has any.
        val nowAt = if (day == today && plan.timed.isNotEmpty()) CalendarDays.nowIndex(plan.timed, now) else -1
        for ((index, event) in plan.timed.withIndex()) {
            if (index == nowAt) item(key = "now") { NowLine(now, setting) }
            item(key = event.event.key) { EventRow(event, setting, Modifier.gemItem(3)) { app.calendar.open(event.event) } }
        }
        if (nowAt == plan.timed.size) item(key = "now") { NowLine(now, setting) }
        item(key = "todo heading") { Box(Modifier.semantics { heading() }) { ListHeading("to-do") } }
        if (todoSource != null) todoLine?.let { line -> item(key = "todo line") { EmptyLine(line) } }
        when {
            todoSource == null -> item(key = "todo none") { EmptyLine(NoTodoSource) }
            due.isEmpty() -> item(key = "todo empty") { EmptyLine(if (day == today) "nothing due today" else "nothing due this day") }
            else -> for (entry in due) item(key = "todo/" + entry.id) { TaskRow(todoSource, entry, setting, day, today, ticked, scope) }
        }
    }
}

/**
 * The day shown, as an item page's title, and its weekday and how far it is from today under it. Held, the date
 * glows as a row's name does; a tap goes back to today.
 */
@Composable
private fun DateHeading(day: LocalDate, today: LocalDate, setting: TimeSetting, modifier: Modifier, onToday: () -> Unit) {
    val palette = LocalPalette.current
    val hold = rememberHold()
    Box(
        modifier.fillMaxWidth().height(gemUnits(DateBlock))
            .gemHold(hold, null, onToday, onClickLabel = "go to today")
            .semantics(mergeDescendants = true) { heading() }
            .padding(horizontal = gemUnits(8f)),
    ) {
        RowText(CalendarDays.titleDate(day, today, setting.locale), GemType.Title, palette.text, Modifier.hangFrom(DateTop, GemType.Title), glow = hold::level)
        RowText(CalendarDays.dayLine(day, today, setting.locale), GemType.Second, palette.text.copy(alpha = 0.6f), Modifier.hangFrom(DateLineTop, GemType.Second))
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
    LazyColumn(
        Modifier.fillMaxSize().scrollBar(state),
        state,
        contentPadding = PaddingValues(bottom = listFoot() + gemUnits(RunOut)),
    ) {
        var slot = 1
        for (plan in days.orEmpty()) {
            val headingSlot = slot++
            item(key = "day" + plan.date) {
                Box(Modifier.gemItem(headingSlot).semantics { heading() }) { ListHeading(CalendarDays.heading(plan.date, today, setting.locale)) }
            }
            for (event in plan.allDay + plan.timed) {
                val rowSlot = slot++
                item(key = "${plan.date}/${event.event.key}") { EventRow(event, setting, Modifier.gemItem(rowSlot)) { app.calendar.open(event.event) } }
            }
        }
        when {
            !complete || (weeks < AgendaMostWeeks && days.isNullOrEmpty()) -> item(key = "loading") { LoadingLine() }
            days.isNullOrEmpty() -> item(key = "empty") { EmptyLine("nothing on your calendars in the next year") }
        }
    }
}

/** The days a span read by [readSpan] from [today] covers, up to its end at [to]: the day it reads past the last is left off. */
private fun spanDays(today: LocalDate, to: Long, setting: TimeSetting): Int =
    (ChronoUnit.DAYS.between(today, dateOf(to, setting)) - 1).toInt().coerceAtLeast(0)
