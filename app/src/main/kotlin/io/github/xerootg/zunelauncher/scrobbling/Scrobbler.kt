package io.github.xerootg.zunelauncher.scrobbling

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * Turns looks at the player into reports: decides whether the item is reported at all (see
 * [ScrobbleSettings.reports]), counts its listening time with a [ListenTally], and hands what
 * that finds to [sender] in [scope]. An item that is not reported is never counted, so nothing
 * about it is sent or kept, and turning its choice on midway starts its count afresh.
 *
 * Kept free of the player so it can be tested; the playback service feeds it on the main thread.
 */
class Scrobbler(private val settings: ScrobbleSettings, private val sender: ListenSender, private val scope: CoroutineScope) {
    private val tally = ListenTally()

    // The play of the item last looked at, or null when that was not reported.
    private var current: Long? = null

    /**
     * Whether a seek within [play] to [toMs] starts the song again as a new play: going back to
     * its start once it has counted, as previous does, means hearing it through again, which can
     * count again. Before it has counted, the time heard so far is kept instead.
     */
    fun startsAgain(play: Long, toMs: Long): Boolean = toMs < START_MS && tally.hasCounted(play)


    /**
     * What the player shows: its [item] (null for nothing, or a video), which [play] of it this
     * is, whether sound comes out, whether the owner paused it, and the time on a clock that only
     * goes forward and on the wall clock.
     */
    fun look(item: PlayedItem?, play: Long, playing: Boolean, paused: Boolean, nowMs: Long, wallMs: Long) {
        val reported = item?.takeIf { settings.reports(it.source, it.kind) }
        val found = tally.observe(reported?.let { play }, playing, paused, reported?.durationMs ?: 0, nowMs, wallMs)
        // On to another play, or to something not reported: a playing-now still waiting for the
        // last one would say something plays that no longer does.
        if (reported?.let { play } != current) {
            current = reported?.let { play }
            sender.nextTurn()
        }
        if (reported == null) return
        for (event in found) {
            when (event) {
                // The place in line is taken here, in the order the reports are made, not when
                // the launched call happens to start.
                Tallied.PlayingNow -> reported.listen(null)?.let {
                    val turn = sender.nextTurn()
                    scope.launch { sender.playingNow(it, turn) }
                }
                // Started even as the service goes away, so a listen heard in its last moment is
                // still written down; only the sending is then left for next time.
                is Tallied.Heard -> reported.listen(event.startedAtMs)?.let { scope.launch(start = CoroutineStart.ATOMIC) { sender.keep(it) } }
            }
        }
    }

    private companion object {
        /** A seek to before this is a seek to the start. */
        const val START_MS = 1_000L
    }
}
