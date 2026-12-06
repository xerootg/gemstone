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
 * Whether a mix with [left] of its songs still queued after the one playing wants more: once
 * fewer than [MIX_AHEAD] are. Only the mix's own songs count, not ones the owner put among them,
 * and they are counted in the queue's own order, so with shuffle on more may come a little early
 * or late.
 */
fun mixWantsMore(left: Int): Boolean = left < MIX_AHEAD

/** How many songs of a mix are left after the one playing before more are asked for. */
const val MIX_AHEAD = 3

/** How many pieces of only songs already queued are skipped through in one go before giving up until the next song. */
private const val MIX_EMPTY_PIECES = 3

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
    // [songs] are every song the mix has queued. [awaiting] is the last one queued until the queue
    // shows it: till then a queue without the mix's songs is one that has not caught up yet, not
    // one the mix has left, and asking again would only ask twice.
    private class Running(val providerId: String, var more: String?, val songs: MutableSet<String>, var awaiting: String?)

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
        val songs = started.mix.songs.map { it.id.encoded }
        running = Running(started.providerId, started.mix.more, songs.toMutableSet(), songs.last())
    }

    /** Asks for more of the mix playing when [queue], playing at [index], is nearly through it; see [Mixes]. */
    suspend fun topUp(index: Int) {
        val mix = running ?: return
        val ids = queue.value.map { it.id.encoded }
        if (mix.awaiting != null) {
            if (mix.awaiting !in ids) return
            mix.awaiting = null
        }
        if (ids.none { it in mix.songs }) {
            running = null
            return
        }
        if (index < 0 || !mixWantsMore(ids.drop(index + 1).count { it in mix.songs })) return
        var token = mix.more
        // A piece of only songs already queued says nothing new will show to call this again, so
        // the next piece is asked for at once; a few times at most, and never twice for one token.
        repeat(MIX_EMPTY_PIECES) {
            val mixes = providers.value.firstOrNull { it.id == mix.providerId }?.mixes
            if (token == null || mixes == null) {
                running = null
                return
            }
            val asked = token
            val answer = withContext(work) { marketCall(timeoutMs) { mixes.moreMix(asked) } }
            // Another mix started, or this one ended, while it was asked.
            if (running !== mix) return
            // The queue may have changed while the catalogue was asked, and [topUp] is not called
            // again until this returns: if the owner played something else meanwhile, or switched
            // the catalogue off, the mix is over, and nothing may be added to what they chose.
            val live = queue.value.map { it.id.encoded }.toSet()
            if (live.none { it in mix.songs } || providers.value.none { it.id == mix.providerId }) {
                running = null
                return
            }
            when (answer) {
                // A catalogue that cannot be reached is asked again as the next song starts.
                is MarketResult.Refused -> {
                    if (!answer.trouble.retryable) running = null
                    return
                }
                is MarketResult.Found -> {
                    val next = answer.value.more?.takeIf { it != asked }
                    mix.more = next
                    token = next
                    val fresh = answer.value.songs.filter { it.id.encoded !in live }.distinctBy { it.id.encoded }
                    if (fresh.isNotEmpty()) {
                        mix.songs += fresh.map { it.id.encoded }
                        mix.awaiting = fresh.last().id.encoded
                        append(fresh)
                        return
                    }
                }
            }
        }
    }

    /** Calls [topUp] in [scope] whenever [queue] or [index] changes, one at a time. */
    fun watch(scope: CoroutineScope, index: StateFlow<Int>) {
        scope.launch { combine(queue, index) { _, i -> i }.collect { topUp(it) } }
    }
}
