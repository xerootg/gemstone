package io.github.xerootg.gemstone.calendar

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import io.github.xerootg.gemstone.settings.readOnResume
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.hangFrom
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * The phone's time zone, clock and language, read again each time the launcher comes back to
 * the front: the system screens that change them are other apps.
 */
@Composable
internal fun rememberTimeSetting(): TimeSetting {
    val context = LocalContext.current
    return readOnResume { TimeSetting(ZoneId.systemDefault(), DateFormat.is24HourFormat(context), Locale.getDefault()) }
}

private const val MINUTE = 60_000L

/** The time now in milliseconds, moving on at the turn of each minute. */
@Composable
internal fun rememberNow(): Long = produceState(System.currentTimeMillis()) {
    while (true) {
        delay(MINUTE - value % MINUTE)
        value = System.currentTimeMillis()
    }
}.value

/** The date [now] falls on in [setting]'s zone. */
internal fun dateOf(now: Long, setting: TimeSetting): LocalDate = Instant.ofEpochMilli(now).atZone(setting.zone).toLocalDate()

/** Events read for a span of time, [from] until [to]. */
internal class EventWindow(val from: Long, val to: Long, val events: List<CalendarEvent>)

/**
 * The events from [from] until [to], read again whenever the calendar changes. While a span
 * starting at [from] is read, the last one read from there stands in, so a span that only grows
 * keeps its list on screen; a span starting elsewhere is null until it is read.
 */
@Composable
internal fun rememberEvents(calendar: CalendarRepo, from: Long, to: Long): EventWindow? {
    val changes by calendar.changes.collectAsState()
    val granted by calendar.granted.collectAsState()
    val window by produceState<EventWindow?>(null, from, to, changes, granted) {
        value = EventWindow(from, to, calendar.read(from, to))
    }
    return window?.takeIf { it.from == from }
}

/** The span to read for the days [first] until [last] (exclusive): a day wider each side, as all-day events stand on UTC midnights. */
internal fun readSpan(first: LocalDate, last: LocalDate, zone: ZoneId): Pair<Long, Long> =
    CalendarDays.bounds(first.minusDays(1), zone).first to CalendarDays.bounds(last, zone).second

// The slim mark of an event's calendar colour before its row, in units.
private const val MarkWidth = 4f
private const val MarkHeight = 44f

/**
 * One event as a row: its title, and under it when it happens and where, with its calendar's
 * colour as a slim mark before both. A tap opens it in the calendar app.
 */
@Composable
internal fun EventRow(day: DayEvent, setting: TimeSetting, modifier: Modifier = Modifier, onClick: () -> Unit) {
    GemRow(
        title = day.event.title.ifBlank { "(no title)" },
        modifier = modifier,
        detail = CalendarDays.detail(day, setting),
        leading = { ColourMark(day.event.color) },
        onClick = onClick,
    )
}

/** An event's calendar colour; a calendar with none takes the accent. The colour is the owner's own choice for that calendar, shown as it is. */
@Composable
private fun ColourMark(color: Int) {
    val shown = if (color == 0) LocalPalette.current.accent else Color(color).copy(alpha = 1f)
    Box(Modifier.size(gemUnits(MarkWidth), gemUnits(MarkHeight)).background(shown))
}

// The "now" line's height, where its word hangs in it, and how far its rule stands from the
// word, in units. The rule runs through the middle of the word's small letters.
private const val NowHeight = 24f
private const val NowTop = 2f
private const val NowGap = 6f
private const val NowRule = 12f

/** Where now stands among a day's events: the word and the time in the accent, and a hairline on to the edge. */
@Composable
internal fun NowLine(now: Long, setting: TimeSetting) {
    val accent = LocalPalette.current.accent
    val unit = gemUnits(1f)
    Row(Modifier.fillMaxWidth().height(gemUnits(NowHeight)).padding(horizontal = gemUnits(8f))) {
        GemText("now ${CalendarDays.clock(now, setting)}", GemType.Heading, Modifier.hangFrom(NowTop, GemType.Heading), color = accent)
        Box(
            Modifier.weight(1f).fillMaxHeight().padding(start = gemUnits(NowGap)).drawBehind {
                val y = unit.toPx() * NowRule
                drawLine(accent, Offset(0f, y), Offset(size.width, y), strokeWidth = unit.toPx())
            },
        )
    }
}

/**
 * What is still ahead today on the visible calendars, for home: the all-day band, then the timed
 * events not yet over. Empty without access, so home's part for it stays hidden.
 */
@Composable
internal fun rememberTodayAhead(calendar: CalendarRepo): List<DayEvent> {
    val granted by calendar.granted.collectAsState()
    if (!granted) return emptyList()
    val setting = rememberTimeSetting()
    val now = rememberNow()
    val today = dateOf(now, setting)
    val (from, to) = remember(today, setting.zone) { readSpan(today, today.plusDays(1), setting.zone) }
    val window = rememberEvents(calendar, from, to) ?: return emptyList()
    return remember(window, today, now, setting.zone) { CalendarDays.ahead(CalendarDays.plan(window.events, today, setting.zone), now) }
}
