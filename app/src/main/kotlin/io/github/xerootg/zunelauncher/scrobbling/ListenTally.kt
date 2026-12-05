package io.github.xerootg.zunelauncher.scrobbling

/** What a look at the player turned up: a song to announce as playing now, or one heard enough to count. */
sealed interface Tallied {
    data object PlayingNow : Tallied

    /** Heard enough to count; the play began at [startedAtMs] on the wall clock. */
    data class Heard(val startedAtMs: Long) : Tallied
}

/**
 * Counts how long the current play of a song has really been heard, and says when to announce
 * it and when it counts as a listen. Kept free of the player so the rule can be tested.
 *
 * Only time that passes while sound comes out counts, read on a clock that never jumps: seeking
 * forward skips no time, and pauses, loading and waiting for data add none. A play is one
 * [play] number; the caller gives a new one each time the player arrives at an item, a repeat of
 * the same song included, so each play can count once.
 */
class ListenTally {
    private var current: Long? = null
    private var heardMs = 0L
    private var playingSince: Long? = null
    private var announced = false
    private var counted = false

    // Outside the reset below, so a play that comes back after a spell of nothing to report
    // cannot count a second time.
    private var lastCounted: Long? = null
    private var startedAtMs = 0L

    /**
     * What the player shows now: which [play] it is on (null for nothing to report), whether
     * sound comes out ([playing]), whether the owner paused it ([paused]), the song's length
     * (zero when not known), the time on a clock that only goes forward ([nowMs]) and on the
     * wall clock ([wallMs]). Called on every change and now and then while playing.
     */
    fun observe(play: Long?, playing: Boolean, paused: Boolean, durationMs: Long, nowMs: Long, wallMs: Long): List<Tallied> {
        if (play != current) {
            current = play
            heardMs = 0
            playingSince = null
            announced = false
            counted = false
            startedAtMs = 0
        }
        if (play == null) return emptyList()
        playingSince?.let { heardMs += (nowMs - it).coerceAtLeast(0) }
        playingSince = if (playing) nowMs else null
        val found = ArrayList<Tallied>(1)
        // A pause by the owner ends the announcement, so playing again announces it again;
        // a stall while loading does not.
        if (paused) announced = false
        if (playing && !announced) {
            announced = true
            if (startedAtMs == 0L) startedAtMs = wallMs
            found += Tallied.PlayingNow
        }
        val needed = neededMs(durationMs)
        if (!counted && play != lastCounted && needed != null && heardMs >= needed) {
            counted = true
            lastCounted = play
            found += Tallied.Heard(startedAtMs)
        }
        return found
    }

    /** Whether [play] has already counted as a listen. */
    fun hasCounted(play: Long): Boolean = lastCounted == play

    companion object {
        /** Songs shorter than this never count. */
        const val SHORTEST_MS = 30_000L

        /** No song needs more than this much heard. */
        const val LONGEST_NEEDED_MS = 4 * 60_000L

        /**
         * How much of a song must be heard for it to count: half its length or four minutes,
         * whichever is less; never for a song under thirty seconds. A song whose length nobody
         * knows needs the four minutes.
         */
        fun neededMs(durationMs: Long): Long? = when {
            durationMs <= 0 -> LONGEST_NEEDED_MS
            durationMs < SHORTEST_MS -> null
            else -> minOf(durationMs / 2, LONGEST_NEEDED_MS)
        }
    }
}
