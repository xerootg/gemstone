package io.github.xerootg.gemstone.clock

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.sp
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.TypeText
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.onOffLine
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/** The page less its sides, in units: the room the clock's figures have. */
private const val PageWidth = 272f - 2f * 8f

/**
 * The size of the clock's large light figures for [text], in sp: the whole size, or smaller so
 * [text] fits the page (a light figure is about half its size wide).
 */
internal fun hugeSize(text: String): Float = minOf(GemType.Huge.fontSize.value, PageWidth / (text.length * 0.5f).coerceAtLeast(1f))

/**
 * A time in the clock's large light figures, 8 in from the page's edge, shrinking to fit.
 * [spoken] is what a screen reader says in its place, as "05:00" reads badly aloud; the figures
 * change many times a second and are never announced.
 */
@Composable
internal fun BigTime(text: String, spoken: String, modifier: Modifier = Modifier) {
    val size = hugeSize(text)
    TypeText(
        text,
        GemType.Huge.copy(fontSize = size.sp, lineHeight = size.sp, color = LocalPalette.current.text),
        modifier.fillMaxWidth().padding(horizontal = gemUnits(8f)).clearAndSetSemantics { contentDescription = spoken },
    )
}

/**
 * [read] now, and again every frame while [moving]: a stopwatch while it runs, a timer while it
 * counts down. Still, it is read where it is asked for. Frames only come while the page is on
 * show, so nothing ticks while the app is away.
 */
@Composable
internal fun rememberWhile(moving: Boolean, read: () -> Long): Long {
    val latest by rememberUpdatedState(read)
    val ticking by produceState(read(), moving) {
        if (moving) while (true) {
            withFrameNanos { }
            value = latest()
        }
    }
    return if (moving) ticking else read()
}

/** The lines the clock writes under its strip and under its rows. Pure, so they can be checked without a phone. */
object ClockLines {
    /**
     * The strip's line on [section]: what is ringing or sleeping after a snooze (in front, or
     * behind what waits in front), what is due next, or where the timer stands. Null where there
     * is nothing to say.
     */
    fun caption(
        section: ClockSection,
        due: Due?,
        waiting: Waiting?,
        timer: Timer,
        now: ZonedDateTime,
        is24: Boolean,
        locale: Locale,
        sleeping: List<Waiting> = emptyList(),
    ): String? {
        if (section == ClockSection.Alarms) {
            val ring = waiting?.takeIf { it.alarmId != null } ?: sleeping.firstOrNull()
            if (ring != null) {
                val againAt = ring.againAt
                return if (againAt == null) "ringing" else "rings again at ${clock(againAt, now.zone, is24, locale)}"
            }
            return due?.let { "next: ${AlarmRules.dueLine(it, now, is24, locale)}" }
        }
        if (section == ClockSection.Timer) {
            if (waiting != null && waiting.alarmId == null) return "time is up"
            val endsAt = timer.endsAt
            if (endsAt != null) return "ends at ${clock(endsAt, now.zone, is24, locale)}"
            return if (timer.leftMs != null) "held" else null
        }
        return null
    }

    /**
     * An alarm row's line: on or off first, then its days, then its name. Ringing, or sleeping
     * after a snooze (in front or behind), it says that in place of its days and its state: a
     * one-time alarm is switched off as it rings, which its line should not say while it does.
     */
    fun alarm(alarm: Alarm, waiting: Waiting?, zone: ZoneId, is24: Boolean, locale: Locale, sleeping: List<Waiting> = emptyList()): String {
        val ring = (listOfNotNull(waiting) + sleeping).firstOrNull { it.alarmId == alarm.id }
        val rings = ring != null
        val againAt = ring?.againAt
        val state = when {
            !rings -> AlarmRules.days(alarm.days, locale)
            againAt == null -> "ringing"
            else -> "snoozed, rings again at ${clock(againAt, zone, is24, locale)}"
        }
        val name = alarm.name.takeIf { it.isNotBlank() }
        return if (rings) listOf(state, name).filterNotNull().joinToString(" · ") else onOffLine(alarm.on, state, name)
    }

    /** A lap's line: how long it took, then where the stopwatch stood. */
    fun lap(lap: Lap): String = "${ClockText.stopwatch(lap.timeMs)} · at ${ClockText.stopwatch(lap.atMs)}"

    private fun clock(at: Long, zone: ZoneId, is24: Boolean, locale: Locale): String =
        AlarmRules.clock(Instant.ofEpochMilli(at).atZone(zone).let { it.hour * 60 + it.minute }, is24, locale)
}
