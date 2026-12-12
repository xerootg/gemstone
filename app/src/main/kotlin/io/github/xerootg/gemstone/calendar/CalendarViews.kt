package io.github.xerootg.gemstone.calendar

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.HairlineThickness
import io.github.xerootg.gemstone.ui.hairlineBrush
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.hangFrom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * The time now in milliseconds, read again at each minute's turn, whenever the clock, date or
 * time zone is changed, and each time the launcher comes back to the front. Minutes are counted
 * by the system's clock rather than a timer, which stops while the phone sleeps: waking the
 * phone after midnight shows the new day at once, not up to a minute later.
 */
@Composable
internal fun rememberNow(): Long {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LifecycleResumeEffect(Unit) {
        now = System.currentTimeMillis()
        onPauseOrDispose {}
    }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                now = System.currentTimeMillis()
            }
        }
        // Not exported: all four are sent by the system, which reaches unexported receivers.
        ContextCompat.registerReceiver(context, receiver, ClockChanges, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    return now
}

private val ClockChanges = IntentFilter().apply {
    addAction(Intent.ACTION_TIME_TICK)
    addAction(Intent.ACTION_TIME_CHANGED)
    addAction(Intent.ACTION_DATE_CHANGED)
    addAction(Intent.ACTION_TIMEZONE_CHANGED)
}

/**
 * The phone's time zone, clock and language, read again whenever [now] moves on: a changed zone
 * or a switch between 12 and 24 hours comes with a clock change, and coming back to the front
 * reads [now] again too, as the system screens that change these are other apps.
 */
@Composable
internal fun rememberTimeSetting(now: Long): TimeSetting {
    val context = LocalContext.current
    return remember(now) { TimeSetting(ZoneId.systemDefault(), DateFormat.is24HourFormat(context), Locale.getDefault()) }
}

/**
 * Whether a calendar app is there to open events in and add them with, or null until known.
 * Asked off the main thread, and again each time the launcher comes back to the front, so one
 * installed meanwhile is found.
 */
@Composable
internal fun rememberHasCalendarApp(calendar: CalendarRepo): Boolean? {
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose {}
    }
    return produceState<Boolean?>(null, resumes) {
        value = withContext(Dispatchers.IO) { calendar.hasCalendarApp() }
    }.value
}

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

// The thin stripe of an event's calendar colour at the screen's edge, outside the margin its
// text hangs from, in units: how wide, and how tall, centred on the row.
private const val StripeWidth = 3f
private const val StripeHeight = 44f

/**
 * One event as a row: its title, and under it when it happens and where, hanging from the same
 * margin as every other list, with its calendar's colour as a thin stripe at the screen's edge
 * beside them. A tap opens it in the calendar app.
 */
@Composable
internal fun EventRow(day: DayEvent, setting: TimeSetting, onClick: () -> Unit) {
    GemRow(
        title = day.event.title.ifBlank { "(no title)" },
        modifier = Modifier.edgeStripe(stripeColour(day.event.color), gemUnits(1f)),
        detail = CalendarDays.detail(day, setting),
        onClick = onClick,
    )
}

/** An event's calendar colour; a calendar with none takes the accent. The colour is the owner's own choice for that calendar, shown as it is. */
@Composable
private fun stripeColour(color: Int): Color = if (color == 0) LocalPalette.current.accent else Color(color).copy(alpha = 1f)

/** A thin stripe of [colour] at the left edge of what it is put on, centred top to bottom; [unit] is one canvas unit. */
private fun Modifier.edgeStripe(colour: Color, unit: Dp): Modifier = drawBehind {
    val px = unit.toPx()
    val height = minOf(StripeHeight * px, size.height)
    drawRect(colour, Offset(0f, (size.height - height) / 2f), Size(StripeWidth * px, height))
}

// The "now" line's height, where its word hangs in it, and how far its rule stands from the
// word, in units. The rule runs through the middle of the word's small letters.
private const val NowHeight = 24f
private const val NowTop = 2f
private const val NowGap = 6f
private const val NowRule = 12f

/**
 * Where now stands among a day's events: the word and the time in the heading type at full
 * brightness, and a feathered hairline on to 8 short of the edge.
 */
@Composable
internal fun NowLine(now: Long, setting: TimeSetting) {
    val text = LocalPalette.current.text
    val unit = gemUnits(1f)
    Row(Modifier.fillMaxWidth().height(gemUnits(NowHeight)).padding(horizontal = gemUnits(8f))) {
        GemText("now ${CalendarDays.clock(now, setting)}", GemType.Heading, Modifier.hangFrom(NowTop, GemType.Heading), color = text)
        Box(
            Modifier.weight(1f).fillMaxHeight().padding(start = gemUnits(NowGap)).drawBehind {
                val thick = unit.toPx() * HairlineThickness
                drawRect(hairlineBrush(text), Offset(0f, unit.toPx() * NowRule - thick / 2), Size(size.width, thick))
            },
        )
    }
}

/**
 * What is still ahead today on the visible calendars, for home: the all-day band, then the timed
 * events not yet over. Empty without access, so home's part for it stays hidden.
 */
@Composable
internal fun rememberTodayAhead(calendar: CalendarRepo, now: Long, setting: TimeSetting): List<DayEvent> {
    val granted by calendar.granted.collectAsState()
    if (!granted) return emptyList()
    val today = dateOf(now, setting)
    val (from, to) = remember(today, setting.zone) { readSpan(today, today.plusDays(1), setting.zone) }
    val window = rememberEvents(calendar, from, to) ?: return emptyList()
    return remember(window, today, now, setting.zone) { CalendarDays.ahead(CalendarDays.plan(window.events, today, setting.zone), now) }
}
