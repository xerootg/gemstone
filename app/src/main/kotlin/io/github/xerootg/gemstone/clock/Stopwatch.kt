package io.github.xerootg.gemstone.clock

import kotlinx.serialization.Serializable

/**
 * The stopwatch: what it had reached before the run under way began ([beforeMs]); when that run
 * began, by the phone's uptime ([startedUp]) and by its clock ([startedAt]), in the start-up
 * [boot] it began in, or all three null while it is stopped; and where each lap was taken, as its
 * reading then, oldest first. It goes on counting while the app is away: the reading is worked
 * out from the clocks each time it is asked for.
 */
@Serializable
data class Stopwatch(
    val beforeMs: Long = 0L,
    val startedUp: Long? = null,
    val startedAt: Long? = null,
    val boot: Int? = null,
    val laps: List<Long> = emptyList(),
) {
    val running: Boolean get() = startedUp != null
}

/**
 * The two clocks a stopwatch reads, both in millis: the phone's uptime since it last started,
 * and its clock; and which start-up of the phone this is ([boot]).
 */
data class Now(val up: Long, val at: Long, val boot: Int)

/** One lap of a stopwatch: which it is, how long it took, and where the stopwatch stood when it was taken. */
data class Lap(val number: Int, val timeMs: Long, val atMs: Long)

/** The stopwatch's rules. Pure, so they can be checked without a phone. */
object StopwatchRules {
    /**
     * Where the stopwatch stands at [now]. Uptime is what it is measured by, as a clock changed
     * under it moves nothing; but a start-up since the run began starts uptime again from zero,
     * so then the phone's clock measures the run instead.
     */
    fun reading(watch: Stopwatch, now: Now): Long {
        val start = watch.startedUp ?: return watch.beforeMs
        val began = watch.startedAt ?: return watch.beforeMs
        val since = if (now.boot == watch.boot && now.up >= start) now.up - start else now.at - began
        return watch.beforeMs + since.coerceAtLeast(0L)
    }

    /** Starts it where it stands, or lets it run on if it already does. */
    fun start(watch: Stopwatch, now: Now): Stopwatch =
        if (watch.running) watch else watch.copy(startedUp = now.up, startedAt = now.at, boot = now.boot)

    /** Stops it where it stands. Its reading and its laps stay until it is reset. */
    fun stop(watch: Stopwatch, now: Now): Stopwatch =
        if (!watch.running) watch else watch.copy(beforeMs = reading(watch, now), startedUp = null, startedAt = null, boot = null)

    /** Back to nothing, with no laps. */
    fun reset(): Stopwatch = Stopwatch()

    /** Takes a lap where it stands; stopped, there is no lap to take. */
    fun lap(watch: Stopwatch, now: Now): Stopwatch =
        if (!watch.running) watch else watch.copy(laps = watch.laps + reading(watch, now))

    /** The laps taken, latest first: each how long it took, and where the stopwatch stood. */
    fun laps(watch: Stopwatch): List<Lap> =
        watch.laps.mapIndexed { index, at -> Lap(index + 1, at - watch.laps.getOrNull(index - 1).orZero(), at) }.asReversed()

    /** The stopwatch as this version keeps it: nothing below zero. */
    fun tidy(watch: Stopwatch): Stopwatch = watch.copy(
        beforeMs = watch.beforeMs.coerceAtLeast(0L),
        laps = watch.laps.map { it.coerceAtLeast(0L) },
    )

    private fun Long?.orZero() = this ?: 0L
}
