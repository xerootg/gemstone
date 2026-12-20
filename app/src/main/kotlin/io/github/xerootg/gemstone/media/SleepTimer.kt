package io.github.xerootg.gemstone.media

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the owner can ask the sleep timer for: a number of minutes of listening, or the end of what plays now. */
sealed interface SleepChoice {
    data class Minutes(val minutes: Int) : SleepChoice

    /** Pause once the song, episode or book playing now comes to its end. */
    data object EndOfItem : SleepChoice
}

/** The minutes the playback page offers, in order. */
val SleepMinutes = listOf(15, 30, 45, 60, 90)

/**
 * Where the sleep timer stands. Minutes count only while something plays, so a pause (a call,
 * a stop to talk) does not spend them: [Counting] holds what was left when it last stopped
 * counting, [leftMs], and [since], the clock reading when it started counting again, or null
 * while playback is paused.
 */
sealed interface SleepState {
    data object Off : SleepState

    data class Counting(val choseMinutes: Int, val leftMs: Long, val since: Long?) : SleepState {
        /** What is left at [now] on the same clock as [since]. Never below nothing. */
        fun left(now: Long): Long = (leftMs - (since?.let { now - it } ?: 0L)).coerceAtLeast(0L)
    }

    data object AtEnd : SleepState
}

/**
 * How loud playback should be with [leftMs] of the timer left: full until the last [SleepFadeMs],
 * then down in a straight line to silence as it runs out, so sleep is not broken by a sudden stop.
 */
fun sleepVolume(leftMs: Long): Float =
    if (leftMs >= SleepFadeMs) 1f else (leftMs.coerceAtLeast(0L).toFloat() / SleepFadeMs)

/** How long the timer's fade takes at its end. */
const val SleepFadeMs = 30_000L

/**
 * The sleep timer, one for the whole launcher: the playback page sets it and the playback service
 * acts on it, pausing when it runs out. It is kept in memory only; a launcher started afresh has none.
 * [clock] reads the time that keeps counting while the phone sleeps (elapsed realtime).
 */
class SleepTimer(private val clock: () -> Long) {
    private val _state = MutableStateFlow<SleepState>(SleepState.Off)
    val state: StateFlow<SleepState> = _state

    /** Starts the timer as [choice] asks, counting from now when [playing], replacing any timer already set. */
    fun set(choice: SleepChoice, playing: Boolean) {
        _state.value = when (choice) {
            is SleepChoice.Minutes -> SleepState.Counting(choice.minutes, choice.minutes * 60_000L, if (playing) clock() else null)
            SleepChoice.EndOfItem -> SleepState.AtEnd
        }
    }

    fun cancel() {
        _state.value = SleepState.Off
    }

    /** Playback started or stopped: minutes count only while it plays. */
    fun playing(playing: Boolean) {
        val now = clock()
        _state.value = when (val s = _state.value) {
            is SleepState.Counting -> when {
                playing && s.since == null -> s.copy(since = now)
                !playing && s.since != null -> s.copy(leftMs = s.left(now), since = null)
                else -> s
            }
            else -> s
        }
    }

    /** What is left now, or null when the timer is not counting minutes. */
    fun leftMs(): Long? = (_state.value as? SleepState.Counting)?.left(clock())

    /** The timer did its work (playback paused): it is off again, so playing on plays on. */
    fun ran() {
        _state.value = SleepState.Off
    }
}

/** The words for what is left: "less than a minute", "1 minute", "23 minutes", "1 hour 5 minutes". */
fun sleepLeftWords(leftMs: Long): String {
    // Rounded up, so "1 minute" means there is still some of it to go.
    val minutes = ((leftMs + 59_999L) / 60_000L).toInt()
    if (leftMs < 60_000L) return "less than a minute"
    val hours = minutes / 60
    val rest = minutes % 60
    val restWords = if (rest == 1) "1 minute" else "$rest minutes"
    return when {
        hours == 0 -> restWords
        rest == 0 -> if (hours == 1) "1 hour" else "$hours hours"
        else -> (if (hours == 1) "1 hour " else "$hours hours ") + restWords
    }
}

/** A choice of minutes as the page lists it: "15 minutes", "1 hour", "1 hour 30 minutes". */
fun sleepMinutesWords(minutes: Int): String = sleepLeftWords(minutes * 60_000L)
