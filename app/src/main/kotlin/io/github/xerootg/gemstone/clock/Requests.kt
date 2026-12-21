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

/** How much of what another app asks for is kept: a name, and a ringtone's address, far longer than any address needs. */
internal object Asked {
    const val MOST_NAME = 60
    const val MOST_ADDRESS = 2048
}

/**
 * Reads the requests above from Android's intents (see [AlarmClock]). Any installed app can send
 * them, as the permission their activity asks for is an ordinary one, so nothing in them is
 * trusted: an extra of the wrong shape reads as not there, and a long name or address is cut.
 */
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
            name = intent.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty().trim().take(Asked.MOST_NAME),
            sound = when {
                ringtone == null || ringtone.isBlank() -> null
                ringtone == AlarmClock.VALUE_RINGTONE_SILENT -> SILENT
                else -> ringtone.take(Asked.MOST_ADDRESS)
            },
            vibrate = intent.getBooleanExtra(AlarmClock.EXTRA_VIBRATE, true),
            skipUi = intent.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false),
        )
    }

    /** SET_TIMER. A length outside a day is no length at all. */
    fun timer(intent: Intent): TimerRequest = TimerRequest(
        lengthMs = intent.getIntExtra(AlarmClock.EXTRA_LENGTH, 0).takeIf { it in 1..24 * 60 * 60 }?.let { it * 1000L },
        name = intent.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty().trim().take(Asked.MOST_NAME),
        skipUi = intent.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false),
    )

    private fun days(intent: Intent): Set<Int> {
        // A list extra is handed back as it was put in, whatever it holds: only whole numbers are days.
        val asked: List<Int> = intent.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS)?.filterIsInstance<Int>()
            ?: intent.getIntArrayExtra(AlarmClock.EXTRA_DAYS)?.toList().orEmpty()
        // Calendar counts the week from sunday and java.time from monday: five days lie between their first days.
        return asked.filter { it in Calendar.SUNDAY..Calendar.SATURDAY }.mapTo(HashSet()) { (it + 5) % 7 + 1 }
    }

    /** The minutes SNOOZE_ALARM asked for, where it asks for any. */
    fun snoozeMinutes(intent: Intent): Int? = intent.getIntExtra(AlarmClock.EXTRA_ALARM_SNOOZE_DURATION, -1).takeIf { it > 0 }
}
