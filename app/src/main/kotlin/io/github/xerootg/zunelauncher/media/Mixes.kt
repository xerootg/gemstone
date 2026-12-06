package io.github.xerootg.zunelauncher.media

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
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

/** How long after a catalogue could not be reached it is asked once more, should nothing else ask first. */
const val MIX_RETRY_MS = 30_000L

/**
 * Starts mixes, and keeps the one playing going. Starting only asks: the screen that was tapped
 * hands what comes back to [play], which queues it. From then on, each time [queue] or its place
 * changes, [topUp] asks the catalogue quietly for more once the mix is nearly over and adds it to
 * the end of the queue through [append].
 *
 * A mix ends, and nothing more is asked for it, as soon as the queue is replaced by anything but
 * the mix itself, which [plays] counts: whatever the owner plays next is theirs, even when it
 * holds songs the mix had queued. It also ends when its songs are gone from the queue (taken out,
 * or replaced from outside the app), when its catalogue is no longer among [providers], when the
 * catalogue has no more to give, or when the catalogue says it needs an update. Nothing ever
 * starts a mix but [start], which a screen calls on the owner's tap. Asking runs in [work], off
 * the thread that calls.
 */
class Mixes(
    private val providers: StateFlow<List<MarketProvider>>,
    private val queue: StateFlow<List<Playable>>,
    private val plays: StateFlow<Long>,
    private val append: (List<Playable>) -> Unit,
    private val work: CoroutineContext = Dispatchers.Default,
    private val timeoutMs: Long = MARKET_TIMEOUT_MS,
) {
    // [play] is the count of [plays] the mix's own queue made; any other means the owner played
    // something else. [songs] are every song the mix has queued, to count those left. [awaiting]
    // is the last one queued until the queue shows it: till then a queue without the mix's songs
    // is one that has not caught up yet, and asking again would only ask twice. [retried] says a
    // catalogue out of reach was already asked once more since it last answered. [used] are the
    // tokens the catalogue has answered, so one handed back again ends the mix instead of looping.
    private class Running(
        val providerId: String,
        val play: Long,
        var more: String?,
        val songs: MutableSet<String>,
        var awaiting: String?,
        var retried: Boolean = false,
        val used: MutableSet<String> = mutableSetOf(),
    )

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

    // Bumped to look again once a catalogue out of reach has had time to come back; see [watch].
    private val retries = MutableStateFlow(0)

    /**
     * Plays [started] through [player], which replaces the queue with its songs, and keeps it
     * going from then on in place of any mix before it. Called on the thread that plays.
     */
    fun play(started: MixStart.Started, player: (List<Playable>) -> Unit) {
        running = null
        val before = plays.value
        player(started.mix.songs)
        // A player that did not replace the queue left nothing of the mix to keep going.
        if (plays.value == before) return
        val songs = started.mix.songs.map { it.id.encoded }
        running = Running(started.providerId, plays.value, started.mix.more, songs.toMutableSet(), songs.last())
    }

    /** Whether [mix] is over by now: replaced by another, by a queue it did not make, or its catalogue gone. */
    private fun over(mix: Running): Boolean =
        running !== mix || plays.value != mix.play || providers.value.none { it.id == mix.providerId }

    /**
     * Asks for more of the mix playing when [queue], playing at [index], is nearly through it; see
     * [Mixes]. Returns true when the catalogue could not be reached and should be asked once more
     * a while later, as nothing in the queue may change to ask again.
     */
    suspend fun topUp(index: Int): Boolean {
        val mix = running ?: return false
        if (over(mix)) {
            if (running === mix) running = null
            return false
        }
        val ids = queue.value.map { it.id.encoded }
        if (mix.awaiting != null) {
            if (mix.awaiting !in ids) return false
            mix.awaiting = null
        }
        if (ids.none { it in mix.songs }) {
            running = null
            return false
        }
        if (index < 0 || !mixWantsMore(ids.drop(index + 1).count { it in mix.songs })) return false
        var token = mix.more
        // A piece of only songs already queued says nothing new will show to call this again, so
        // the next piece is asked for at once; a few times at most, and never twice for one token.
        repeat(MIX_EMPTY_PIECES) {
            val mixes = providers.value.firstOrNull { it.id == mix.providerId }?.mixes
            if (token == null || mixes == null) {
                running = null
                return false
            }
            val asked = token
            val answer = withContext(work) { marketCall(timeoutMs) { mixes.moreMix(asked) } }
            // Another mix started, or this one ended, while it was asked.
            if (running !== mix) return false
            // The queue may have changed while the catalogue was asked, and [topUp] is not called
            // again until this returns: if the owner played something else meanwhile, or switched
            // the catalogue off, the mix is over, and nothing may be added to what they chose.
            val live = queue.value.map { it.id.encoded }.toSet()
            if (over(mix) || live.none { it in mix.songs }) {
                running = null
                return false
            }
            when (answer) {
                // A catalogue that cannot be reached is asked again as the next song starts, or
                // once a while later should none.
                is MarketResult.Refused -> {
                    if (!answer.trouble.retryable) {
                        running = null
                        return false
                    }
                    return !mix.retried.also { mix.retried = true }
                }
                is MarketResult.Found -> {
                    mix.retried = false
                    mix.used += asked
                    val next = answer.value.more?.takeIf { it !in mix.used }
                    mix.more = next
                    token = next
                    val fresh = answer.value.songs.filter { it.id.encoded !in live }.distinctBy { it.id.encoded }
                    if (fresh.isNotEmpty()) {
                        mix.songs += fresh.map { it.id.encoded }
                        mix.awaiting = fresh.last().id.encoded
                        append(fresh)
                        return false
                    }
                }
            }
        }
        return false
    }

    /**
     * Calls [topUp] in [scope] whenever [queue], [index] or [providers] change, one at a time, and
     * once more [MIX_RETRY_MS] after a catalogue could not be reached.
     */
    fun watch(scope: CoroutineScope, index: StateFlow<Int>) {
        scope.launch {
            combine(queue, index, providers, retries) { _, i, _, _ -> i }.collect {
                if (topUp(it)) {
                    scope.launch {
                        delay(MIX_RETRY_MS)
                        retries.update { n -> n + 1 }
                    }
                }
            }
        }
    }
}
