package io.github.xerootg.zunelauncher.scrobbling

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Sends what [Scrobbler] finds to the account in [settings]: playing-now reports at once and
 * never again, and listens through [queue], oldest first, in batches.
 *
 * A listen is taken off the queue only when the service answers that it took it, with two
 * exceptions. Listens the service turns down as malformed would never be taken, so they are sent
 * in smaller and smaller batches until the one at fault is found, and that one is dropped. And
 * when a batch went out whole but no answer came (the link dropped or the answer was too slow),
 * the service may already have it: the batch is dropped rather than sent again, since a listen
 * counted twice stays on the owner's profile while one lost goes unnoticed. Anything that
 * certainly did not arrive, or that the service answered it failed to take, stays for later.
 *
 * A refused token stops all sending, keeps the queue, and is shown on the scrobbling page until
 * a token is saved again. Nothing here is logged except the kind of an unexpected error.
 */
class ListenSender(
    private val settings: ScrobbleSettings,
    private val queue: ListenQueue,
    private val clientFor: (HttpUrl) -> ListenBrainzClient,
) {
    // One sending at a time, so the queue goes out in order and nothing is sent by two at once.
    private val sending = Mutex()

    /** Keeps [listen] and sends whatever waits. */
    suspend fun keep(listen: Listen) {
        queue.add(listen)
        flush()
    }

    /** Says [listen] is playing now, once; a failure is let go, as a later song will say it again. */
    suspend fun playingNow(listen: Listen) {
        val (client, token) = ready() ?: return
        if (client.playingNow(token, listen) == Sent.Refused) settings.refuse(token)
    }

    /** Sends whatever waits, until the queue is empty or sending stops working for now. */
    suspend fun flush() = sending.withLock {
        var most = ListenBrainzClient.MOST
        while (true) {
            val (client, token) = ready() ?: return@withLock
            val batch = queue.oldest(most)
            if (batch.isEmpty()) return@withLock
            when (client.submit(token, batch)) {
                Sent.Accepted, Sent.MaybeSent -> queue.remove(batch)
                Sent.Refused -> return@withLock settings.refuse(token)
                Sent.NotSent -> return@withLock
                Sent.Rejected -> if (batch.size == 1) queue.remove(batch) else most = batch.size / 2
            }
            // After a batch that went through, back to full batches.
            if (batch.size == 1) most = ListenBrainzClient.MOST
        }
    }

    // The client and token to send with, or null when nothing may be sent: scrobbling off, no
    // token, or one the service refused.
    private fun ready(): Pair<ListenBrainzClient, String>? {
        if (!settings.on.value || settings.refused.value) return null
        val account = settings.signedIn.value ?: return null
        val base = account.address.toHttpUrlOrNull() ?: return null
        val token = settings.token() ?: return null
        return clientFor(base) to token
    }
}
