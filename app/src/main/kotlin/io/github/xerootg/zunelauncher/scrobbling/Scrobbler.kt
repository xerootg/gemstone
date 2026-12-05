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

    /**
     * What the player shows: its [item] (null for nothing, or a video), which [play] of it this
     * is, whether sound comes out, whether the owner paused it, and the time on a clock that only
     * goes forward and on the wall clock.
     */
    fun look(item: PlayedItem?, play: Long, playing: Boolean, paused: Boolean, nowMs: Long, wallMs: Long) {
        val reported = item?.takeIf { settings.reports(it.source, it.kind) }
        val found = tally.observe(reported?.let { play }, playing, paused, reported?.durationMs ?: 0, nowMs, wallMs)
        if (reported == null) return
        for (event in found) {
            when (event) {
                Tallied.PlayingNow -> reported.listen(null)?.let { scope.launch { sender.playingNow(it) } }
                // Started even as the service goes away, so a listen heard in its last moment is
                // still written down; only the sending is then left for next time.
                is Tallied.Heard -> reported.listen(event.startedAtMs)?.let { scope.launch(start = CoroutineStart.ATOMIC) { sender.keep(it) } }
            }
        }
    }
}
