package io.github.xerootg.zunelauncher.media

import io.github.xerootg.zunelauncher.media.PlayReport.Stage

/**
 * Turns what the player is doing into the reports a source gets through [MediaSource.report]:
 * started once an item first plays, progress every [EVERY_MS] while it plays and whenever it
 * pauses or plays again, and stopped when the player moves to another item, reaches the end,
 * or goes away. Kept free of the player so the rules can be tested; the service feeds it.
 */
class PlayReports(private val send: (MediaId, PlayReport) -> Unit) {
    private var current: MediaId? = null
    private var started = false
    private var playing = false
    private var positionMs = 0L
    private var sentAt = 0L

    /**
     * What the player shows now: its item, its position in that item and whether it is heard.
     * Called on every change and every second or so while playing.
     */
    fun observe(id: MediaId?, positionMs: Long, playing: Boolean, nowMs: Long) {
        if (id != current) {
            // The position given is the new item's; the old one stopped where it was last seen.
            stop()
            current = id
        }
        if (id == null) return
        when {
            !started && playing -> {
                started = true
                sentAt = nowMs
                send(id, PlayReport(Stage.Started, positionMs, paused = false))
            }
            started && (playing != this.playing || nowMs - sentAt >= EVERY_MS) -> {
                sentAt = nowMs
                send(id, PlayReport(Stage.Progress, positionMs, paused = !playing))
            }
        }
        this.positionMs = positionMs
        this.playing = playing
    }

    /**
     * The item stopped where it was last seen: the queue ended or the player is going away.
     * Playing it again afterwards starts it again.
     */
    fun stop() {
        val id = current ?: return
        if (started) send(id, PlayReport(Stage.Stopped, positionMs, paused = true))
        started = false
        playing = false
    }

    companion object {
        /** How often progress goes out while an item plays. */
        const val EVERY_MS = 10_000L
    }
}
