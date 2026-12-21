package io.github.xerootg.gemstone.clock

import java.util.Locale

/** A notice's or a screen's words: a title, and the line under it. */
data class Words(val title: String, val text: String)

/**
 * What an alarm or the timer is called while it rings and when it has gone unheard. Pure, so it
 * can be checked without a phone.
 */
object RingWords {
    /** Ringing: an alarm by its name or its time, with the other under it; the timer by its name, or as "time is up". */
    fun ringing(alarm: Alarm?, timer: String, is24: Boolean, locale: Locale): Words {
        if (alarm == null) return Words(named(timer, "timer"), "time is up")
        val time = AlarmRules.clock(alarm.minuteOfDay, is24, locale)
        return if (alarm.name.isBlank()) Words(time, "alarm") else Words(alarm.name, time)
    }

    /**
     * Gone unheard. [alarm] is the one with [alarmId], or null once it has gone from the list
     * (one another app asked for); with no [alarmId] it was the timer.
     */
    fun missed(alarmId: String?, alarm: Alarm?, timer: String, is24: Boolean, locale: Locale): Words {
        if (alarmId == null) return Words("timer missed", named(timer, "timer"))
        val line = listOfNotNull(alarm?.name?.takeIf { it.isNotBlank() }, alarm?.let { AlarmRules.clock(it.minuteOfDay, is24, locale) }).joinToString(" · ")
        return Words("alarm missed", line)
    }

    /** Several gone unheard at once, as after a night the phone was off: one notice naming each, by its own line. */
    fun missedMany(missed: List<Words>): Words {
        val first = missed.firstOrNull() ?: return Words("", "")
        if (missed.size == 1) return first
        val lines = missed.map { it.text }.filter { it.isNotBlank() }
        return Words("${missed.size} alarms missed", lines.joinToString(", "))
    }

    private fun named(name: String, plain: String): String = name.ifBlank { plain }
}
