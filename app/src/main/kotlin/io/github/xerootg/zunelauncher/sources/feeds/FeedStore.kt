package io.github.xerootg.zunelauncher.sources.feeds

import android.util.AtomicFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest

/** Named texts kept on the phone; files there, a map in tests. */
interface Blobs {
    fun read(name: String): String?

    /** Writes [text] whole, or removes it when null. */
    fun write(name: String, text: String?)
}

/** Each text a file in [dir], written whole or not at all, so a write cut short leaves the last one. */
class FileBlobs(private val dir: File) : Blobs {
    override fun read(name: String): String? = try {
        AtomicFile(File(dir, name)).readFully().toString(Charsets.UTF_8)
    } catch (e: FileNotFoundException) {
        null
    }

    override fun write(name: String, text: String?) {
        val file = AtomicFile(File(dir, name))
        if (text == null) return file.delete()
        dir.mkdirs()
        val out = file.startWrite()
        try {
            out.write(text.toByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }
}

/**
 * The podcasts subscribed to by feed address, where the owner is in each episode, and what is
 * waiting to go to a sync server, kept in [state]; each feed's episodes as last read are kept
 * apart in [lists], outside backups, since they can always be read again.
 *
 * Read lazily, on first use, which is always off the main thread. Every change is written at
 * once except a playing episode's place, which is written now and then and whenever it stops
 * (see [setPlay]). Changes are recorded for sync only while an account is syncing ([beginSync]),
 * so a phone that never syncs keeps no growing list of them.
 */
internal class FeedStore(private val state: Blobs, private val lists: Blobs, private val clock: () -> Long) {
    private val lock = Any()
    private var loaded: FeedState? = null
    private val feeds = HashMap<String, Feed?>()

    private val _revision = MutableStateFlow(0)

    /** Goes up when anything a page shows has changed: subscriptions, episodes, or where the owner is. */
    val revision: StateFlow<Int> = _revision

    private fun now(): FeedState = loaded ?: read().also { loaded = it }

    private fun read(): FeedState = try {
        state.read(STATE)?.let { json.decodeFromString(FeedState.serializer(), it) } ?: FeedState()
    } catch (e: Exception) {
        // Unreadable means nothing kept; the owner subscribes again rather than the page failing.
        FeedState()
    }

    private fun change(announce: Boolean = true, update: (FeedState) -> FeedState) = synchronized(lock) {
        val next = update(now())
        loaded = next
        state.write(STATE, json.encodeToString(FeedState.serializer(), next))
        if (announce) _revision.update { it + 1 }
    }

    fun subscriptions(): List<Subscription> = synchronized(lock) { now().subscriptions }

    /** The subscription whose [keyOf] is [key]. */
    fun subscription(key: String): Subscription? = synchronized(lock) { now().subscriptions.firstOrNull { keyOf(it.url) == key } }

    /** The feed's episodes as last read, or null when it has not been read yet. */
    fun feed(url: String): Feed? = synchronized(lock) {
        feeds.getOrPut(keyOf(url)) {
            try {
                lists.read(listName(url))?.let { json.decodeFromString(Feed.serializer(), it) }
            } catch (e: Exception) {
                null
            }
        }
    }

    /** Subscribes to [url], read as [feed]; false when already subscribed. */
    fun subscribe(url: String, feed: Feed, etag: String?, modified: String?): Boolean {
        var added = false
        change { now ->
            if (now.subscriptions.any { it.url == url }) return@change now
            added = true
            keep(url, feed)
            val subscription = Subscription(url, feed.title, feed.author, feed.image, etag, modified, clock())
            now.copy(subscriptions = now.subscriptions + subscription, sync = now.sync.recording { it.copy(added = it.added + url, removed = it.removed - url) })
        }
        return added
    }

    /** Unsubscribes from [url] and lets its episode list go; the places in its episodes stay, should it come back. */
    fun unsubscribe(url: String) = change { now ->
        forget(url)
        now.copy(subscriptions = now.subscriptions.filter { it.url != url }, sync = now.sync.recording { it.copy(added = it.added - url, removed = it.removed + url) })
    }

    /** The feed at [url] was read afresh as [feed]. */
    fun refreshed(url: String, feed: Feed, etag: String?, modified: String?) = change { now ->
        if (now.subscriptions.none { it.url == url }) return@change now
        keep(url, feed)
        now.copy(subscriptions = now.subscriptions.map { if (it.url == url) it.copy(title = feed.title, author = feed.author, image = feed.image, etag = etag, modified = modified, refreshedAt = clock()) else it })
    }

    /** The feed at [url] was asked for and had not changed. */
    fun unchanged(url: String) = change(announce = false) { now ->
        now.copy(subscriptions = now.subscriptions.map { if (it.url == url) it.copy(refreshedAt = clock()) else it })
    }

    /** Where the owner is in the episode whose file is at [episode]. */
    fun play(episode: String): PlayState? = synchronized(lock) { now().plays[episode] }

    /**
     * Sets where the owner is in [episode] of the feed at [podcast]. Written to storage only when
     * [save] (a stop, a pause, the end, or a while since the last write), and screens told only
     * then; a play heard from [startedMs] is also recorded for sync then.
     */
    fun setPlay(podcast: String, episode: FeedEpisode, play: PlayState, startedMs: Long, save: Boolean) {
        if (!save) {
            synchronized(lock) { loaded = now().let { it.copy(plays = it.plays + (episode.url to play)) } }
            return
        }
        change { now ->
            val pending = PendingPlay(podcast, episode.url, episode.guid, startedMs / 1000, play.positionMs / 1000, play.durationMs / 1000, play.at)
            now.copy(plays = now.plays + (episode.url to play), sync = now.sync.recording { it.copy(plays = it.plays + (episode.url to pending)) })
        }
    }

    // ---- Sync, for the one account syncing at a time.

    fun sync(): SyncState = synchronized(lock) { now().sync }

    /**
     * Starts recording changes for [account]. A different account than last time starts over:
     * the server's timestamps mean nothing to it, and every subscription here is news to it.
     */
    fun beginSync(account: String) = change(announce = false) { now ->
        if (now.sync.account == account) now else now.copy(sync = SyncState(account = account, added = now.subscriptions.mapTo(LinkedHashSet()) { it.url }))
    }

    /** Stops recording changes for [account] and forgets what was waiting for it: it was signed out of. */
    fun endSync(account: String) = change(announce = false) { now ->
        if (now.sync.account == account) now.copy(sync = SyncState()) else now
    }

    /**
     * What the server says changed in the subscriptions since last asked, at its timestamp
     * [since]. A change made here and not yet sent is newer, and wins. Returns the addresses
     * newly subscribed to, which have no episodes until they are read.
     */
    fun remoteSubscriptions(added: List<String>, removed: List<String>, since: Long): List<String> {
        val fresh = ArrayList<String>()
        change { now ->
            val pending = now.sync
            val drop = removed.filter { it !in pending.added }.toSet()
            drop.forEach(::forget)
            val have = now.subscriptions.mapTo(HashSet()) { it.url }
            val add = added.filter { it.isNotBlank() && it !in have && it !in pending.removed && it !in drop }.distinct()
            fresh += add
            now.copy(
                subscriptions = now.subscriptions.filter { it.url !in drop } + add.map { Subscription(it) },
                sync = pending.copy(subscriptionsSince = since),
            )
        }
        return fresh
    }

    /**
     * The server took [added] and [removed] at its timestamp [since], and gave cleaned addresses
     * for some ([rewrites], old to new; an empty new address means it would not take that one).
     */
    fun subscriptionsSent(added: Set<String>, removed: Set<String>, since: Long, rewrites: Map<String, String>) = change { now ->
        val renamed = rewrites.filter { (old, new) -> new.isNotBlank() && new != old }
        renamed.forEach { (old, new) -> feeds.remove(keyOf(old))?.let { feed -> keep(new, feed) }; lists.write(listName(old), null) }
        now.copy(
            subscriptions = now.subscriptions.map { sub -> renamed[sub.url]?.let { sub.copy(url = it) } ?: sub }.distinctBy { it.url },
            sync = now.sync.copy(added = now.sync.added - added, removed = now.sync.removed - removed, subscriptionsSince = since),
        )
    }

    /** The plays waiting to be sent, oldest first. */
    fun pendingPlays(): List<PendingPlay> = synchronized(lock) { now().sync.plays.values.sortedBy { it.at } }

    /** The server took [sent]; any of them played on since stays to be sent again. */
    fun playsSent(sent: List<PendingPlay>) = change(announce = false) { now ->
        now.copy(sync = now.sync.copy(plays = now.sync.plays.filter { (episode, play) -> sent.none { it.episode == episode && it.at == play.at } }))
    }

    /**
     * What the server says about [episode]: where it was left ([play]), or that it is new again
     * (null), as of [at]. Taken only when newer than what is known here, waiting to be sent included.
     */
    fun remotePlay(episode: String, play: PlayState?, at: Long) = synchronized(lock) {
        val now = now()
        val known = maxOf(now.plays[episode]?.at ?: Long.MIN_VALUE, now.sync.plays[episode]?.at ?: Long.MIN_VALUE)
        if (at <= known) return@synchronized
        change { it.copy(plays = if (play == null) it.plays - episode else it.plays + (episode to play)) }
    }

    /** Sets the timestamp of the episode actions heard so far. */
    fun actionsHeard(since: Long) = change(announce = false) { it.copy(sync = it.sync.copy(actionsSince = since)) }

    private fun SyncState.recording(change: (SyncState) -> SyncState) = if (account == null) this else change(this)

    private fun keep(url: String, feed: Feed) {
        feeds[keyOf(url)] = feed
        lists.write(listName(url), json.encodeToString(Feed.serializer(), feed))
    }

    private fun forget(url: String) {
        feeds.remove(keyOf(url))
        lists.write(listName(url), null)
    }

    private fun listName(url: String) = "feed-${keyOf(url)}.json"

    companion object {
        private const val STATE = "feeds.json"
        private val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }

        /**
         * The short name of an address, used in ids and file names instead of the address
         * itself: a private feed's address is a password of sorts, and ids reach the media
         * session and the queue.
         */
        fun keyOf(url: String): String =
            MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    }
}
