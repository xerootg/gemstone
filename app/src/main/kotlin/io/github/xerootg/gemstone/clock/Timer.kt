package io.github.xerootg.gemstone.clock

import kotlinx.serialization.Serializable

/**
 * The one timer: how long it runs ([lengthMs]), kept while it is idle for the next run, and a
 * name another app gave it. While it runs, [endsAt] is when it ends by the phone's clock; held,
 * [leftMs] is what was left when it was held. Neither, and it is idle.
 */
@Serializable
data class Timer(
    val lengthMs: Long,
    val name: String = "",
    val endsAt: Long? = null,
    val leftMs: Long? = null,
)

/** Where the timer stands: idle, running, or held with a rest still to run. */
enum class TimerState { Idle, Running, Held }

/** The timer's rules. Pure, so they can be checked without a phone. */
object TimerRules {
    /** The least and the most a timer runs: a second, and a day, which is Android's own limit on one another app asks for. */
    const val LEAST_MS = 1000L
    const val MOST_MS = 24 * 60 * 60 * 1000L

    /** How long the timer runs before any length is chosen: five minutes. */
    const val FIRST_MS = 5 * 60 * 1000L

    /** Where [timer] stands at [now]. One whose end has passed waits for Android to say so, and still counts as running. */
    fun state(timer: Timer, now: Long): TimerState = when {
        timer.endsAt != null -> TimerState.Running
        timer.leftMs != null -> TimerState.Held
        else -> TimerState.Idle
    }

    /** What is left in millis, never less than nothing: the count while it runs, the held rest, or the whole length while idle. */
    fun left(timer: Timer, now: Long): Long = when {
        timer.endsAt != null -> (timer.endsAt - now).coerceAtLeast(0L)
        timer.leftMs != null -> timer.leftMs
        else -> timer.lengthMs
    }

    /** Runs it from where it stood: the held rest, or the whole length. */
    fun start(timer: Timer, now: Long): Timer = timer.copy(endsAt = now + (timer.leftMs ?: timer.lengthMs), leftMs = null)

    /** Holds it where it stands, keeping what is left. */
    fun hold(timer: Timer, now: Long): Timer =
        if (timer.endsAt == null) timer else timer.copy(endsAt = null, leftMs = (timer.endsAt - now).coerceAtLeast(0L))

    /** Stops it altogether; its length stays for the next run. */
    fun cancel(timer: Timer): Timer = timer.copy(endsAt = null, leftMs = null)

    /** A timer of [lengthMs] to run from its start, as long as a timer may be. */
    fun ofLength(lengthMs: Long, name: String = "") = Timer(lengthMs.coerceIn(LEAST_MS, MOST_MS), name)

    /** The timer as this version keeps it: a length a timer may have, running or held but never both. */
    fun tidy(timer: Timer): Timer = when {
        timer.endsAt != null -> timer.copy(leftMs = null, lengthMs = timer.lengthMs.coerceIn(LEAST_MS, MOST_MS))
        else -> timer.copy(lengthMs = timer.lengthMs.coerceIn(LEAST_MS, MOST_MS))
    }

    /** A length typed as an [hour] and a [minute]: a day at most. Null for what is no length. */
    fun typed(hour: String, minute: String): Long? {
        val h = hour.trim().toIntOrNull() ?: return null
        val m = minute.trim().toIntOrNull() ?: return null
        if (m !in 0..59 || h !in 0..24 || h == 24 && m != 0 || h == 0 && m == 0) return null
        return (h * 60 + m) * 60 * 1000L
    }

    /** A length as an hour and a minute, for the boxes it is typed into. */
    fun split(lengthMs: Long): Pair<Int, Int> {
        val minutes = lengthMs / 60_000L
        return (minutes / 60).toInt() to (minutes % 60).toInt()
    }
}
