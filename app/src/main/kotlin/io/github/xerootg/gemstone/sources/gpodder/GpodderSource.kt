package io.github.xerootg.gemstone.sources.gpodder

import io.github.xerootg.gemstone.media.Album
import io.github.xerootg.gemstone.media.Artist
import io.github.xerootg.gemstone.media.Genre
import io.github.xerootg.gemstone.media.MediaId
import io.github.xerootg.gemstone.media.Shelf
import io.github.xerootg.gemstone.media.SourceAccess
import io.github.xerootg.gemstone.media.SourceTrouble
import io.github.xerootg.gemstone.media.Track
import io.github.xerootg.gemstone.sources.ServerSource
import io.github.xerootg.gemstone.sources.feeds.FeedSource
import io.github.xerootg.gemstone.sources.feeds.FeedStore
import io.github.xerootg.gemstone.sources.feeds.FeedSync
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * A gpodder sync account. It lists nothing of its own: it keeps the podcasts subscribed to by
 * feed address ([feeds]) in step with the server, so several apps share one list of
 * subscriptions and where each episode was left. It is a source so that it sits with the other
 * accounts and its trouble shows on the podcasts page in one line like theirs.
 *
 * A round of sync runs when the podcasts page opens or is pulled, shortly after any change here
 * (a subscription, an episode stopped or heard), when the app comes back after a while, and when
 * the owner taps the line saying the server is in trouble. Changes waiting to go up are stored
 * with the feeds, so a server out of reach loses nothing; they go up on the next round that works.
 *
 * Only one sync account is [active] at a time: an account kept while another keeps the feeds in
 * step asks nothing and records nothing, so the two never pull the subscriptions two ways.
 */
class GpodderSource internal constructor(
    override val name: String,
    private val client: GpodderApi?,
    private val feeds: FeedSource,
    caption: String,
    private val warn: (String) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    private val active: Boolean = true,
) : ServerSource, FeedSync {
    override val shelves = setOf(Shelf.Podcasts)
    // The server and user name go in too, so an account edited to point elsewhere starts its record over.
    override val key = "$name/${client?.device}/${client?.let { FeedStore.keyOf("${it.base}|${it.user}") }}"

    private val _access = MutableStateFlow(SourceAccess(audio = false, video = false, trouble = SourceTrouble.SignedOut.takeIf { client == null }))
    override val access: StateFlow<SourceAccess> = _access
    override val revision: StateFlow<Int> = MutableStateFlow(0)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val sync = client?.takeIf { active }?.let { GpodderSync(it, feeds.store, key, caption, feeds::readNew, begin = { feeds.beginRound(this) }) }

    @Volatile
    private var syncedAt = 0L

    init {
        if (sync != null) {
            scope.launch {
                while (wake.receiveCatching().isSuccess) {
                    // A pause and the stop after it, or several unsubscribes, go up as one round.
                    delay(SETTLE_MS)
                    wake.tryReceive()
                    round(sync)
                }
            }
            feeds.attach(this)
        }
    }

    private suspend fun round(sync: GpodderSync) {
        try {
            sync.run()
            syncedAt = clock()
            _access.value = SourceAccess(audio = false, video = false)
        } catch (e: GpodderException) {
            warn(e.message.orEmpty())
            _access.value = SourceAccess(audio = false, video = false, trouble = e.trouble)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Anything else (a full disk, an answer this app cannot read) ends this round only,
            // never the loop; the kind of trouble is all that is told.
            warn("sync round failed: ${e.javaClass.simpleName}")
            _access.value = SourceAccess(audio = false, video = false, trouble = SourceTrouble.Failed)
        }
    }

    override fun changed() {
        wake.trySend(Unit)
    }

    override fun refresh() {
        if (clock() - syncedAt > STALE_MS) changed()
    }

    override fun retry() = changed()

    /** Ends the session on the server, and lets go of what was waiting to be sent to it. */
    override suspend fun signOut() {
        try {
            client?.leave()
        } catch (e: GpodderException) {
            warn("could not sign out on the server: ${e.message}")
        }
        feeds.forgetSync(key)
    }

    override fun close() {
        feeds.detach(this)
        wake.close()
        scope.cancel()
    }

    // A sync account lists nothing itself.
    override suspend fun artists() = emptyList<Artist>()

    override suspend fun albums(within: MediaId, limit: Int) = emptyList<Album>()

    override suspend fun albumPage(from: Int, count: Int) = emptyList<Album>()

    override suspend fun tracks(within: MediaId) = emptyList<Track>()

    override suspend fun trackPage(from: Int, count: Int) = emptyList<Track>()

    override suspend fun genres() = emptyList<Genre>()

    internal companion object {
        /** How long after a change a round waits for more changes to go with it. */
        const val SETTLE_MS = 2_000L

        /** How long a round is trusted when the app comes back. */
        const val STALE_MS = 15 * 60 * 1000L
    }
}
