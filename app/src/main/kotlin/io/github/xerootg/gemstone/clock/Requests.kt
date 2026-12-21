package io.github.xerootg.gemstone.clock

import android.content.Intent
import android.provider.AlarmClock
import java.util.Calendar

/**
 * What another app asked of the clock through Android's alarm intents, read from the intent's
 * extras before anything is done with it.
 */
data class AlarmRequest(
    /** The time asked for, as minutes after midnight, or null for the clock's own form. */
    val minuteOfDay: Int?,
    val days: Set<Int>,
    val name: String,
    /** The phone's own alarm sound when null, [SILENT], or a ringtone's address. */
    val sound: String?,
    val vibrate: Boolean,
    val skipUi: Boolean,
)

/** What another app asked with SET_TIMER: [lengthMs], or null for the clock's own page. */
data class TimerRequest(val lengthMs: Long?, val name: String, val skipUi: Boolean)

/** Reads the requests above from Android's intents (see [AlarmClock]). */
object Requests {
    /**
     * SET_ALARM. An hour outside the day is no time at all, and minutes outside the hour are
     * none; the days come as the week's own count (sunday 1 to saturday 7), as a list or an array.
     */
    fun alarm(intent: Intent): AlarmRequest {
        val hour = intent.getIntExtra(AlarmClock.EXTRA_HOUR, -1).takeIf { it in 0..23 }
        val minute = intent.getIntExtra(AlarmClock.EXTRA_MINUTES, 0).takeIf { it in 0..59 } ?: 0
        val ringtone = intent.getStringExtra(AlarmClock.EXTRA_RINGTONE)
        return AlarmRequest(
            minuteOfDay = hour?.let { it * 60 + minute },
            days = days(intent),
            name = intent.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty().trim(),
            sound = when {
                ringtone == null || ringtone.isBlank() -> null
                ringtone == AlarmClock.VALUE_RINGTONE_SILENT -> SILENT
                else -> ringtone
            },
            vibrate = intent.getBooleanExtra(AlarmClock.EXTRA_VIBRATE, true),
            skipUi = intent.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false),
        )
    }

    /** SET_TIMER. A length outside a day is no length at all. */
    fun timer(intent: Intent): TimerRequest = TimerRequest(
        lengthMs = intent.getIntExtra(AlarmClock.EXTRA_LENGTH, 0).takeIf { it in 1..24 * 60 * 60 }?.let { it * 1000L },
        name = intent.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty().trim(),
        skipUi = intent.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false),
    )

    private fun days(intent: Intent): Set<Int> {
        val asked = intent.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS)?.toList()
            ?: intent.getIntArrayExtra(AlarmClock.EXTRA_DAYS)?.toList().orEmpty()
        // Calendar counts the week from sunday and java.time from monday: five days lie between their first days.
        return asked.filter { it in Calendar.SUNDAY..Calendar.SATURDAY }.mapTo(HashSet()) { (it + 5) % 7 + 1 }
    }

    /** The minutes SNOOZE_ALARM asked for, where it asks for any. */
    fun snoozeMinutes(intent: Intent): Int? = intent.getIntExtra(AlarmClock.EXTRA_ALARM_SNOOZE_DURATION, -1).takeIf { it > 0 }
}
