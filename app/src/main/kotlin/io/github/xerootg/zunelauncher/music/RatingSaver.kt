package io.github.xerootg.zunelauncher.music

import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.MediaSource
import io.github.xerootg.zunelauncher.media.Rating
import io.github.xerootg.zunelauncher.media.Ratings
import io.github.xerootg.zunelauncher.media.SourceTrouble
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** How long the line saying a rating was not saved stays up. */
const val NotSavedMs = 3_000L

/** How long a rating waits before it is saved, in case another tap steps past it. */
const val SettleMs = 500L

/**
 * Every rating the owner sets, from the heart or a menu, goes through here. It lives as long
 * as the app, in [scope], so a slow save still reports how it went after the screen that asked
 * has gone.
 *
 * A new rating shows at once in [pending] while the source saves it. It waits [settleMs] first,
 * and one that a later tap for the same song has replaced by then is never saved: stepping
 * through a look on the way to another does not change the server for the look passed over.
 * Each source saves its ratings one at a time in the order they were set, so the last one set
 * is the one that stands; sources do not wait on each other, so a server timing out never holds
 * up a rating of the phone's own music. Only the last rating set for a song says how it went: an earlier one failing says nothing when a later one
 * saved, and once the last is done the song shows what the source holds. A failure becomes
 * [notice] for [holdMs], and goes to that rating's own `onTrouble`.
 *
 * A server that has just failed answers a rating at once with that failure; [retry] asks the
 * servers again first, for a rating the owner explicitly tried again.
 */
class RatingSaver(
    private val source: MediaSource,
    private val scope: CoroutineScope,
    private val retry: () -> Unit = {},
    private val holdMs: Long = NotSavedMs,
    private val settleMs: Long = SettleMs,
) {
    /** The line saying the last rating set for [id] was not saved. */
    class Notice(val id: MediaId, val line: String)

    private val _pending = MutableStateFlow<Map<MediaId, Rating>>(emptyMap())

    /** Ratings set but not yet saved, by song; each shows in place of what the source knew. */
    val pending: StateFlow<Map<MediaId, Rating>> = _pending

    private val _notice = MutableStateFlow<Notice?>(null)
    val notice: StateFlow<Notice?> = _notice

    // One queue of saves per source, by source name; guarded by itself.
    private val locks = HashMap<String, Mutex>()

    // How many ratings have been set for each song still saving, so only the last reports.
    private val latest = HashMap<MediaId, Int>()

    /** What to show for [id]: a rating still saving, or else what the source knows. */
    fun shown(id: MediaId, ratings: Ratings, pending: Map<MediaId, Rating> = _pending.value): Rating = pending[id] ?: ratings[id]

    /** Sets [id] to [rating]; [again] when the owner asked to try a failed one again. */
    fun set(id: MediaId, rating: Rating, again: Boolean = false, onTrouble: (SourceTrouble) -> Unit = {}) {
        if (again) retry()
        val mine = synchronized(latest) { ((latest[id] ?: 0) + 1).also { latest[id] = it } }
        _pending.update { it + (id to rating) }
        // Started at once on the caller's thread, and every one waits as long, so each joins
        // its source's queue in the order it was set.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            delay(settleMs)
            val lock = synchronized(locks) { locks.getOrPut(id.source) { Mutex() } }
            val trouble = lock.withLock { if (isLatest(id, mine)) source.rate(id, rating) else null }
            val last = synchronized(latest) { (latest[id] == mine).also { if (it) latest.remove(id) } }
            if (!last) return@launch
            _pending.update { it - id }
            if (trouble == null) {
                _notice.update { it?.takeUnless { notice -> notice.id == id } }
                return@launch
            }
            val notice = Notice(id, notSavedLine(trouble))
            _notice.value = notice
            onTrouble(trouble)
            delay(holdMs)
            _notice.compareAndSet(notice, null)
        }
    }

    private fun isLatest(id: MediaId, mine: Int) = synchronized(latest) { latest[id] == mine }
}
