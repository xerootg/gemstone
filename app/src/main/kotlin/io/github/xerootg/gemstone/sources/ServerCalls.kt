package io.github.xerootg.gemstone.sources

import io.github.xerootg.gemstone.media.SourceAccess
import io.github.xerootg.gemstone.media.SourceTrouble
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * A failed server call, as the screens will describe it. [aboutServer] says the whole server
 * cannot be used now (no answer, an untrusted certificate, a refused sign-in, an answer that is
 * not its API); an error about the one thing asked for is not. The message names only the kind
 * of trouble, never an address, so it is safe to log.
 */
open class ServerException(val trouble: SourceTrouble, val aboutServer: Boolean, message: String) : Exception(message)

/**
 * How one server source is doing, shared by every kind of server: its access and revision for
 * the screens, recent answers kept for a few minutes so the rows of a list asking for the same
 * thing do not each ask the server, and the rules for trouble.
 *
 * A call failing in a way that says the server cannot be used puts the source in trouble; an
 * error about one item only empties that answer. The trouble ends when one of the calls that
 * failed answers again, or on [refresh] or [retry], and only then are screens told to ask
 * again: other calls succeeding meanwhile say nothing about the server as a whole, and treating
 * them as recovery would reload every list each time a row loads on a flaky link. For
 * [FAIL_FAST_MS] after a call says the server cannot be used, every call that would go to the
 * server fails at once the same way instead, and the app coming back does not ask it again
 * either, so a server out of reach (the phone away from home, say) does not make each list wait
 * out a timeout before the phone's own content shows; answers kept from before still serve, and
 * [retry] asks at once. [onAskAgain] lets the source drop what it worked out from old answers.
 */
class ServerCalls(
    private val signedIn: Boolean,
    private val ready: SourceAccess,
    private val clock: () -> Long,
    private val onAskAgain: () -> Unit = {},
) {
    private val _access = MutableStateFlow(if (signedIn) ready else SourceAccess(false, false, trouble = SourceTrouble.SignedOut))
    val access: StateFlow<SourceAccess> = _access

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision

    private class Recent(val at: Long, val answer: Any)

    // Recent answers by call, least used dropped first; side answers are kept apart, so that a
    // long listening session asking about each song's artist does not push the lists' answers
    // out, and so are the marketplace's, so that browsing its shelves does not either. All
    // guarded by [recent].
    private val recent = recentStore(RECENT)
    private val sideRecent = recentStore(SIDE_RECENT)
    private val marketRecent = recentStore(MARKET_RECENT)

    // Side calls that failed lately, by call, so that the callers queued behind one fail with
    // it instead of each waiting out its own timeout. Guarded by [recent].
    private val sideFailed = HashMap<String, Pair<Long, ServerException>>()

    // The calls whose failure put the source in trouble, and when and how the server last
    // failed; all guarded by [failing].
    private val failing = HashSet<String>()
    private var failedAt = 0L
    private var failure: ServerException? = null

    @Volatile
    private var askedAt = clock()

    /**
     * Asks everything again when the server was in trouble, or when what was asked is getting
     * old: the app coming back is when the owner may have fixed the server or added to it. A
     * server that failed only moments ago is left alone; asking it straight away would only make
     * the lists wait for it again.
     */
    fun refresh() {
        if (!signedIn) return
        val now = clock()
        if (_access.value.trouble != null) {
            if (synchronized(failing) { now - failedAt < FAIL_FAST_MS }) return
        } else if (now - askedAt <= STALE_MS) {
            return
        }
        forgetAnswers()
        askAgain()
    }

    /**
     * Asks the server again at once when it is in trouble, and lets side calls that failed lately
     * go out again: the owner tapped a line saying something could not be read.
     */
    fun retry() {
        synchronized(recent) { sideFailed.clear() }
        if (signedIn && _access.value.trouble != null) askAgain()
    }

    /** Drops every kept answer and tells screens to ask again: what the server holds has changed. */
    fun changed() {
        forgetAnswers()
        _revision.update { it + 1 }
    }

    /** How the server last failed, while calls still fail at once for it; null otherwise. */
    fun recentFailure(): ServerException? = synchronized(failing) { failure?.takeIf { clock() - failedAt < FAIL_FAST_MS } }

    private fun forgetAnswers() = synchronized(recent) {
        recent.clear()
        sideRecent.clear()
        marketRecent.clear()
        sideFailed.clear()
    }

    // Asked afresh, the server shows whether it is still in trouble.
    private fun askAgain() {
        synchronized(failing) {
            failing.clear()
            failure = null
            _access.value = ready
        }
        onAskAgain()
        askedAt = clock()
        _revision.update { it + 1 }
    }

    /**
     * The answer to the call named [key], kept for a few minutes, or asked of the server with
     * [ask] and kept. Fails at once while the server is known to be out of use.
     *
     * A [side] call is for a feature the lists do not need: its failing never puts the source
     * in trouble or starts the wait, since a call the server is slow at or does not offer says
     * nothing about whether the lists can load. Its answering ends a trouble only when its call
     * is one of those whose failure began it. A side call that failed fails again at once for
     * [SIDE_FAIL_MS], so a slow server is not asked the same thing by each caller in turn.
     *
     * A [market] call is the marketplace reading the server: it counts as the lists' calls do,
     * but its answer is kept apart from theirs. Any kept answer serves any call of the same key.
     */
    @Suppress("UNCHECKED_CAST")
    suspend fun <R : Any> call(key: String, side: Boolean = false, market: Boolean = false, ask: suspend () -> R): R {
        val now = clock()
        synchronized(recent) {
            // Each store is checked for a fresh answer, so one that has run out cannot hide another's.
            val kept = listOf(recent[key], sideRecent[key], marketRecent[key]).firstOrNull { it != null && now - it.at < RECENT_MS }
            kept?.let { return it.answer as R }
            if (side) sideFailed[key]?.takeIf { now - it.first < SIDE_FAIL_MS }?.let { throw it.second }
        }
        recentFailure()?.let { throw it }
        val answer = try {
            ask()
        } catch (e: ServerException) {
            if (side) synchronized(recent) { sideFailed[key] = clock() to e }
            if (e.aboutServer && !side) {
                synchronized(failing) {
                    failing += key
                    failure = e
                    failedAt = clock()
                    _access.value = SourceAccess(audio = false, video = false, trouble = e.trouble)
                }
            }
            throw e
        }
        synchronized(recent) {
            val store = when {
                side -> sideRecent
                market -> marketRecent
                else -> recent
            }
            store[key] = Recent(now, answer)
            sideFailed.remove(key)
        }
        // One of the calls that failed answering is the end of the trouble; lists shown empty
        // meanwhile are asked again, once.
        val over = synchronized(failing) {
            failing.remove(key).also {
                if (it) {
                    failing.clear()
                    failure = null
                    _access.value = ready
                }
            }
        }
        if (over) _revision.update { it + 1 }
        return answer
    }

    /** Runs a call, turning a failure into [empty]; [call] has already said why, where it matters. */
    suspend fun <T> guard(empty: T, warn: (String) -> Unit, block: suspend () -> T): T {
        if (!signedIn) return empty
        return try {
            block()
        } catch (e: ServerException) {
            warn(e.message.orEmpty())
            empty
        }
    }

    companion object {
        const val RECENT = 64
        const val SIDE_RECENT = 16
        const val MARKET_RECENT = 32
        const val SIDE_FAIL_MS = 30 * 1000L
        const val RECENT_MS = 5 * 60 * 1000L
        const val STALE_MS = 15 * 60 * 1000L
        const val FAIL_FAST_MS = 60 * 1000L

        private fun recentStore(limit: Int) = object : LinkedHashMap<String, Recent>(limit, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Recent>?) = size > limit
        }
    }
}
