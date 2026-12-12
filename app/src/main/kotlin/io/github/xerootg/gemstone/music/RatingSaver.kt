package io.github.xerootg.gemstone.music

import io.github.xerootg.gemstone.media.MediaId
import io.github.xerootg.gemstone.media.MediaSource
import io.github.xerootg.gemstone.media.Rating
import io.github.xerootg.gemstone.media.Ratings
import io.github.xerootg.gemstone.media.SourceTrouble
import io.github.xerootg.gemstone.net.WaitingWrites
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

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
 * A rating its server could not be reached for (the phone offline, or the server out of reach)
 * is not lost: it is kept in [waiting], on the phone, and keeps showing, and [sendWaiting] sends
 * it once the network is back. Setting a rating is the same however often it is sent, so the
 * last one set is the one that stands; one that a newer rating of the song replaced meanwhile is
 * let go unsent.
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
    private val waiting: WaitingWrites<Rating>? = null,
    private val io: CoroutineDispatcher = Dispatchers.IO,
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

    // Held through each round of [sendWaiting].
    private val sending = Mutex()

    init {
        // Ratings left waiting when the app last closed show again, under any set since.
        if (waiting != null) {
            scope.launch {
                val kept = runCatching { withContext(io) { waiting.all() } }.getOrDefault(emptyMap()).mapNotNull { (key, rating) -> MediaId.decode(key)?.let { it to rating } }.toMap()
                _pending.update { kept + it }
            }
        }
    }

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
            save(id, rating, mine, onTrouble = onTrouble)
        }
    }

    /**
     * Sends every rating left waiting, each once, for when the network is back. One the owner
     * set again meanwhile is left to that newer one.
     */
    fun sendWaiting() {
        val keep = waiting ?: return
        scope.launch {
            // One round at a time, each waiting for its saves to end: a second round asked for
            // meanwhile (the network coming back in two steps) then reads only what is still waiting.
            sending.withLock {
                coroutineScope {
                    val kept = runCatching { withContext(io) { keep.all() } }.getOrDefault(emptyMap())
                    for ((key, rating) in kept) {
                        val id = MediaId.decode(key) ?: continue
                        val mine = synchronized(latest) {
                            if (id in latest) return@synchronized null
                            1.also { latest[id] = it }
                        } ?: continue
                        launch { save(id, rating, mine, again = true) {} }
                    }
                }
            }
        }
    }

    // Saves the rating set as turn [mine] for [id], if it is still the latest, and says how it went.
    // What is kept on the phone changes under the source's lock too, so an older save can never
    // keep or drop a rating after a newer one of the same song has been saved. A rating sent
    // [again] from the waiting list that still cannot go waits on quietly: it said so when first held.
    private suspend fun save(id: MediaId, rating: Rating, mine: Int, again: Boolean = false, onTrouble: (SourceTrouble) -> Unit) {
        val lock = synchronized(locks) { locks.getOrPut(id.source) { Mutex() } }
        var held = false
        val trouble = lock.withLock {
            val trouble = if (isLatest(id, mine)) source.rate(id, rating) else null
            val last = synchronized(latest) { (latest[id] == mine).also { if (it) latest.remove(id) } }
            if (!last) return
            val unreached = trouble == SourceTrouble.Offline || trouble == SourceTrouble.Unreachable
            // Storage refusing to keep it, it cannot wait: it fails as it would have without a queue.
            val keep = waiting
            held = keep != null && unreached && runCatching { withContext(io) { keep.put(id.encoded, rating) } }.isSuccess
            // Not kept, or let go: a copy left behind only means a rating sent again, which changes nothing.
            if (!held && keep != null) runCatching { withContext(io) { keep.remove(id.encoded) } }
            trouble
        }
        if (held && trouble != null) {
            // Kept, and still shown, until it can be sent.
            if (!again) show(Notice(id, waitingLine(trouble)))
            return
        }
        // Shown no longer, unless the owner has set the song again meanwhile.
        _pending.update { if (synchronized(latest) { id in latest }) it else it - id }
        if (trouble == null) {
            _notice.update { it?.takeUnless { notice -> notice.id == id } }
            return
        }
        onTrouble(trouble)
        show(Notice(id, notSavedLine(trouble)))
    }

    private suspend fun show(notice: Notice) {
        _notice.value = notice
        delay(holdMs)
        _notice.compareAndSet(notice, null)
    }

    private fun isLatest(id: MediaId, mine: Int) = synchronized(latest) { latest[id] == mine }
}
