package io.github.xerootg.gemstone.sources.gpodder

import io.github.xerootg.gemstone.sources.feeds.FeedDates
import io.github.xerootg.gemstone.sources.feeds.FeedStore
import io.github.xerootg.gemstone.sources.feeds.PendingPlay
import io.github.xerootg.gemstone.sources.feeds.PlayState
import io.github.xerootg.gemstone.sources.feeds.RemotePlay
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * One round of keeping the feeds on this phone and a sync server in step, in the order that
 * loses nothing: what changed on the server is heard first, then what changed here is sent.
 *
 * Subscriptions: the server's additions and removals since last time are taken, except where
 * this phone changed the same feed since and has not said so yet (the newer change wins); then
 * this phone's own changes go up, and any address the server cleaned up is used from then on.
 * Episode actions: the latest play of each episode since last time is taken where it is newer
 * than what this phone knows, and "new" puts an episode back to unheard; then this phone's
 * plays go up. Each step moves the server's timestamps on only once it has worked, so a round
 * cut short by a dead link is simply done again next time; nothing waiting is lost.
 *
 * The first round introduces this phone to the server, in whatever way it asks (see
 * [GpodderApi.introduce]).
 */
internal class GpodderSync(
    private val client: GpodderApi,
    private val store: FeedStore,
    private val account: String,
    private val caption: String,
    private val readNew: (List<String>) -> Unit,
    /** Makes the record this account's before a round; false once another account has replaced it. */
    private val begin: () -> Boolean,
) {
    private var introduced = false

    suspend fun run() {
        // A round must never mix this account's server with another's record.
        if (!begin()) return
        if (!introduced) {
            client.introduce(caption)
            introduced = true
        }
        subscriptions()
        actions()
    }

    // Every read below is of this account's record only: a round still finishing after its account
    // was replaced stops there, so what waits for the new account never goes to the old server.

    private suspend fun subscriptions() {
        val remote = client.subscriptions((store.syncOf(account) ?: return).subscriptionsSince)
        readNew(store.remoteSubscriptions(account, remote.add, remote.remove, remote.timestamp))
        val pending = store.syncOf(account) ?: return
        if (pending.added.isEmpty() && pending.removed.isEmpty()) return
        val reply = client.sendSubscriptions(pending.added, pending.removed)
        store.subscriptionsSent(account, pending.added, pending.removed, reply.rewrites())
    }

    private suspend fun actions() {
        val heard = client.actions((store.syncOf(account) ?: return).actionsSince)
        store.remotePlays(
            account,
            heard.actions.mapNotNull { action ->
                if (action.episode.isBlank()) return@mapNotNull null
                val at = FeedDates.dateMs(action.timestamp)
                when (action.action.lowercase()) {
                    "play" -> playOf(action, at)?.let { RemotePlay(action.podcast, action.episode, it, at) }
                    "new" -> RemotePlay(action.podcast, action.episode, null, at)
                    else -> null
                }
            },
        )
        store.actionsHeard(account, heard.timestamp)
        for (batch in store.pendingPlays(account).chunked(BATCH)) {
            client.sendActions(batch.map(::actionOf))
            store.playsSent(account, batch)
        }
    }

    private fun actionOf(play: PendingPlay): ActionOut {
        // The API takes a start and a length only together with a position; a length not known is left out.
        val known = play.totalS > 0
        return ActionOut(
            podcast = play.podcast,
            episode = play.episode,
            device = client.device,
            action = "play",
            timestamp = timestampOf(play.at),
            guid = play.guid,
            started = play.startedS.takeIf { known },
            position = play.positionS,
            total = play.totalS.takeIf { known },
        )
    }

    companion object {
        /** How many actions go up in one call. */
        const val BATCH = 100

        /** How near its end a play counts as heard through. */
        private const val END_S = 5.0

        /** Where a received play left its episode; null when it says nothing of where. */
        fun playOf(action: ActionIn, at: Long): PlayState? {
            val position = action.position?.takeIf { it >= 0 && it.isFinite() } ?: return null
            val total = action.total?.takeIf { it > 0 && it.isFinite() } ?: 0.0
            val finished = total > 0 && position >= total - END_S
            return PlayState((position * 1000).toLong(), (total * 1000).toLong(), finished, at)
        }

        /** A time as the API writes it: UTC, to the second, with no zone named. */
        fun timestampOf(ms: Long): String = FORMAT.format(Instant.ofEpochMilli(ms))

        private val FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss").withZone(ZoneOffset.UTC)
    }
}
