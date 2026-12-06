package io.github.xerootg.zunelauncher.media

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** What a mix is started from: one song, or an artist by name. */
sealed interface MixSeed {
    data class Song(val song: Playable) : MixSeed
    data class Artist(val name: String) : MixSeed
}

/** What asking for a mix came to; all but [Started] are one line for the owner. */
sealed interface MixStart {
    /** No catalogue that makes mixes is switched on, so nobody was asked. */
    data object Off : MixStart

    /** The catalogue [name] has nothing that matches the seed surely enough. */
    data class NoMatch(val name: String) : MixStart

    /** The catalogue [name] answered with a mix of no songs. */
    data class Empty(val name: String) : MixStart

    data class Refused(val name: String, val trouble: MarketTrouble) : MixStart
    data class Started(val providerId: String, val mix: MarketMix) : MixStart
}

/** The catalogue that makes mixes, of those switched on, or null when none is. */
fun mixerOf(providers: List<MarketProvider>): MarketProvider? = providers.firstOrNull { it.mixes != null }

/** Whether [song] can seed a mix at all: songs can, spoken word and anything else cannot. */
fun mixable(song: Playable): Boolean = song.id.kind == MediaId.Kind.Track && !song.spoken

/** Who made [song], as its name is matched by. */
fun artistOf(song: Playable): String = (song as? Track)?.artist ?: song.subtitle

/**
 * Whether a mix whose last song is queued at [last] wants more while the queue plays at [index]:
 * once fewer than [MIX_AHEAD] of its songs are left after the one playing. Counted in the queue's
 * own order, so with shuffle on more may come a little early or late.
 */
fun mixWantsMore(last: Int, index: Int): Boolean = last >= 0 && index >= 0 && last - index < MIX_AHEAD

/** How many songs of a mix are left after the one playing before more are asked for. */
const val MIX_AHEAD = 3

/**
 * Starts mixes, and keeps the one playing going. Starting only asks: the screen that was tapped
 * queues what comes back and then [follow]s it. From then on, each time [queue] or its place
 * changes, [topUp] asks the catalogue quietly for more once the mix is nearly over and adds it to
 * the end of the queue through [append].
 *
 * A mix ends, and nothing more is asked for it, when its songs are gone from the queue (something
 * else was played, or its catalogue was switched off and took them), when its catalogue is no
 * longer among [providers], when the catalogue has no more to give, or when the catalogue says it
 * needs an update. Nothing ever starts a mix but [start], which a screen calls on the owner's tap.
 * Asking runs in [work], off the thread that calls.
 */
class Mixes(
    private val providers: StateFlow<List<MarketProvider>>,
    private val queue: StateFlow<List<Playable>>,
    private val append: (List<Playable>) -> Unit,
    private val work: CoroutineContext = Dispatchers.Default,
    private val timeoutMs: Long = MARKET_TIMEOUT_MS,
) {
    // [seen] once the queue has shown [last]: until then a queue without it is one that has not
    // caught up yet, not one the mix has left.
    private class Running(val providerId: String, var more: String?, var last: String, var seen: Boolean = false)

    private var running: Running? = null

    /** Asks for a mix from [seed]; nothing is queued. With no catalogue that makes mixes, nobody is asked. */
    suspend fun start(seed: MixSeed): MixStart {
        val provider = mixerOf(providers.value) ?: return MixStart.Off
        val mixes = provider.mixes ?: return MixStart.Off
        val answer = withContext(work) {
            marketCall(timeoutMs) {
                when (seed) {
                    // The catalogue's own song is its own seed; any other is matched by name.
                    is MixSeed.Song -> if (seed.song.id.source == provider.id) {
                        mixes.songMix(seed.song.id.key)
                    } else {
                        mixes.matchedSongMix(seed.song.title, artistOf(seed.song))
                    }
                    is MixSeed.Artist -> mixes.artistMix(seed.name)
                }
            }
        }
        return when (answer) {
            is MarketResult.Refused -> MixStart.Refused(provider.name, answer.trouble)
            is MarketResult.Found -> {
                val mix = answer.value ?: return MixStart.NoMatch(provider.name)
                if (mix.songs.isEmpty()) MixStart.Empty(provider.name) else MixStart.Started(provider.id, mix)
            }
        }
    }

    /** Keeps [started] going from now on, in place of any mix before it; called as its songs are queued. */
    fun follow(started: MixStart.Started) {
        running = Running(started.providerId, started.mix.more, started.mix.songs.last().id.encoded)
    }

    /** Asks for more of the mix playing when [queue], playing at [index], is nearly through it; see [Mixes]. */
    suspend fun topUp(index: Int) {
        val mix = running ?: return
        val ids = queue.value.map { it.id.encoded }
        val last = ids.lastIndexOf(mix.last)
        if (last < 0) {
            if (mix.seen) running = null
            return
        }
        mix.seen = true
        if (!mixWantsMore(last, index)) return
        val token = mix.more
        val mixes = providers.value.firstOrNull { it.id == mix.providerId }?.mixes
        if (token == null || mixes == null) {
            running = null
            return
        }
        val answer = withContext(work) { marketCall(timeoutMs) { mixes.moreMix(token) } }
        // Another mix started, or this one ended, while it was asked.
        if (running !== mix) return
        // The queue may have changed while the catalogue was asked, and [topUp] is not called again
        // until this returns: if the owner played something else meanwhile, the mix is over, and
        // nothing may be added to the end of what they chose.
        val live = queue.value.map { it.id.encoded }.toSet()
        if (mix.last !in live) {
            running = null
            return
        }
        when (answer) {
            // A catalogue that cannot be reached is asked again as the next song starts.
            is MarketResult.Refused -> if (!answer.trouble.retryable) running = null
            is MarketResult.Found -> {
                mix.more = answer.value.more
                val fresh = answer.value.songs.filter { it.id.encoded !in live }.distinctBy { it.id.encoded }
                if (fresh.isEmpty()) {
                    if (mix.more == null) running = null
                    return
                }
                mix.last = fresh.last().id.encoded
                mix.seen = false
                append(fresh)
            }
        }
    }

    /** Calls [topUp] in [scope] whenever [queue] or [index] changes, one at a time. */
    fun watch(scope: CoroutineScope, index: StateFlow<Int>) {
        scope.launch { combine(queue, index) { _, i -> i }.collect { topUp(it) } }
    }
}
