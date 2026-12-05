package io.github.xerootg.zunelauncher.sources.feeds

import kotlinx.serialization.Serializable

/** A podcast feed as read: the show, and its episodes newest first. */
@Serializable
internal data class Feed(
    val title: String,
    val author: String = "",
    val image: String? = null,
    val episodes: List<FeedEpisode> = emptyList(),
)

/**
 * One episode as the feed gives it. [url] is its sound file, which is also how sync servers
 * name the episode; [guid] is the feed's own name for it where it gives one.
 */
@Serializable
internal data class FeedEpisode(
    val url: String,
    val title: String,
    val guid: String? = null,
    val publishedMs: Long = 0,
    val durationMs: Long = 0,
    val description: String = "",
    val image: String? = null,
) {
    /** [FeedStore.keyOf] its file's address, worked out once: every listing names each episode by it. */
    val key by lazy { FeedStore.keyOf(url) }
}

/**
 * A feed subscribed to. [url] is its address exactly as subscribed to, which is how sync
 * servers name it. The title and picture are the feed's own, read on each refresh, and empty
 * until it has been read once. [etag] and [modified] let a refresh ask only for a changed feed.
 * [episodeCount] is how many episodes its list as last read holds, so the list of shows never
 * has to read any show's episodes. [formerKeys] are the keys of addresses a sync server replaced
 * with [url], so ids made under them still name this show.
 */
@Serializable
internal data class Subscription(
    val url: String,
    val title: String = "",
    val author: String = "",
    val image: String? = null,
    val etag: String? = null,
    val modified: String? = null,
    val refreshedAt: Long = 0,
    val episodeCount: Int = 0,
    val formerKeys: Set<String> = emptySet(),
) {
    /** [FeedStore.keyOf] its address, worked out once: every lookup by id compares it. */
    val key by lazy { FeedStore.keyOf(url) }
}

/**
 * Where the owner is in one episode: [positionMs] into it, of [durationMs] when known, and
 * whether it was heard to the end. [at] is when that changed, in milliseconds since 1970, so a
 * newer word from a sync server can take its place and an older one cannot.
 */
@Serializable
internal data class PlayState(
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val finished: Boolean = false,
    val at: Long = 0,
)

/** What a sync server says of the episode whose file is at [episode], of the show at [podcast], as of [at]: where it was left, or new again (null [play]). */
internal class RemotePlay(val podcast: String, val episode: String, val play: PlayState?, val at: Long)

/** A play not yet told to the sync server, in its own terms: seconds, and the feed's and file's addresses. */
@Serializable
internal data class PendingPlay(
    val podcast: String,
    val episode: String,
    val guid: String? = null,
    val startedS: Long,
    val positionS: Long,
    val totalS: Long,
    val at: Long,
)

/**
 * Where syncing with the account named [account] has got to: the server's own timestamps for
 * subscriptions and for episode actions, and every change made on this phone since it last
 * heard, kept until the server takes it. Plays are kept by episode, latest only, as that is all
 * the server keeps.
 */
@Serializable
internal data class SyncState(
    val account: String? = null,
    val subscriptionsSince: Long = 0,
    val actionsSince: Long = 0,
    val added: Set<String> = emptySet(),
    val removed: Set<String> = emptySet(),
    val plays: Map<String, PendingPlay> = emptyMap(),
)

/** Everything kept about feeds but the episode lists: what is subscribed to, where the owner is in each episode by its file's address, and sync. */
@Serializable
internal data class FeedState(
    val subscriptions: List<Subscription> = emptyList(),
    val plays: Map<String, PlayState> = emptyMap(),
    val sync: SyncState = SyncState(),
)
