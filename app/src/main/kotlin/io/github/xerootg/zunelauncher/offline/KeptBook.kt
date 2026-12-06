package io.github.xerootg.zunelauncher.offline

import io.github.xerootg.zunelauncher.media.Book
import io.github.xerootg.zunelauncher.media.Episode
import io.github.xerootg.zunelauncher.media.LateAddress
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.Playable
import io.github.xerootg.zunelauncher.media.Track
import kotlinx.serialization.Serializable

/**
 * One item kept on the phone, with what is needed to list it and queue it with no connection:
 * names and artwork as its source gave them (artwork is a late address or a public one, never a
 * signed one). [failure] is why its download last failed, in a few words, until it is kept again.
 */
@Serializable
data class KeptItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val album: String? = null,
    val artwork: String? = null,
    val durationMs: Long = 0,
    val artistId: String? = null,
    val albumId: String? = null,
    val failure: String? = null,
) {
    val mediaId: MediaId? get() = MediaId.decode(id)

    /** The item as its kind of playable, so lists and the queue take it as they take the source's own. */
    fun playable(): Playable? {
        val id = mediaId ?: return null
        val uri = LateAddress.media(id)
        return when (id.kind) {
            MediaId.Kind.Track -> Track(id, title, subtitle, artistId?.let(MediaId::decode), album.orEmpty(), albumId?.let(MediaId::decode), null, null, durationMs, artwork, uri)
            MediaId.Kind.Episode -> Episode(id, title, subtitle, 0, durationMs, artwork, uri)
            MediaId.Kind.Book -> Book(id, title, subtitle, "", durationMs, artwork, uri)
            else -> null
        }
    }

    companion object {
        fun of(item: Playable) = KeptItem(
            id = item.id.encoded,
            title = item.title,
            subtitle = item.subtitle,
            album = item.album,
            artwork = item.artwork,
            durationMs = item.durationMs,
            artistId = (item as? Track)?.artistId?.encoded,
            albumId = (item as? Track)?.albumId?.encoded,
        )
    }
}

/**
 * Something kept whole: an album, a playlist or a podcast. [key] names it (an album's id, or a
 * catalogue's own key for a playlist); [members] are the items kept for it, in its own order.
 */
@Serializable
data class KeptGroup(
    val key: String,
    val title: String,
    val subtitle: String = "",
    val artwork: String? = null,
    val members: List<String> = emptyList(),
)

/**
 * Everything kept and why. An item stays while it was kept by itself ([alone]) or belongs to a
 * kept group; taking away the last reason takes the item off the phone. Changes give a new
 * value and the ids that are no longer kept, whose files are then removed.
 */
@Serializable
data class KeptBook(
    val items: Map<String, KeptItem> = emptyMap(),
    val groups: Map<String, KeptGroup> = emptyMap(),
    val alone: Set<String> = emptySet(),
) {
    fun isKept(id: String) = id in items

    /**
     * Keeps [kept], as the members of [group] when there is one, else each by itself. An item
     * kept again loses the failure it had, so keeping is also how a failed download is tried
     * again; anything else it had is replaced by what it is now. A group kept again keeps the
     * members it had as well, after its members now, so nothing it held is left without a reason.
     */
    fun keep(kept: List<KeptItem>, group: KeptGroup? = null): KeptBook {
        val fresh = kept.distinctBy { it.id }
        val nextItems = items + fresh.associate { it.id to it.copy(failure = null) }
        return if (group == null) {
            copy(items = nextItems, alone = alone + fresh.map { it.id })
        } else {
            val members = (fresh.map { it.id } + groups[group.key]?.members.orEmpty()).distinct()
            copy(items = nextItems, groups = groups + (group.key to group.copy(members = members)))
        }
    }

    /**
     * Takes [key] off the phone: a group with every member nothing else keeps, or one item, which
     * also leaves every group it was in (the rest of an album stays). Groups left empty go too.
     */
    fun remove(key: String): Pair<KeptBook, Set<String>> {
        val group = groups[key]
        return if (group != null) {
            val left = copy(groups = groups - key)
            val orphans = group.members.filterTo(HashSet()) { !left.holds(it) }
            left.drop(orphans) to orphans
        } else if (key in items) {
            val left = copy(alone = alone - key, groups = groups.mapValues { (_, g) -> g.copy(members = g.members - key) })
            left.drop(setOf(key)) to setOf(key)
        } else {
            this to emptySet()
        }
    }

    /** Takes every item of [source] off the phone, as when its account is removed. */
    fun removeSource(source: String): Pair<KeptBook, Set<String>> {
        val gone = items.values.filter { it.mediaId?.source == source }.mapTo(HashSet()) { it.id }
        if (gone.isEmpty()) return this to emptySet()
        val left = copy(alone = alone - gone, groups = groups.mapValues { (_, g) -> g.copy(members = g.members - gone) })
        return left.drop(gone) to gone
    }

    /** Notes why [id]'s download failed, or clears it with null. */
    fun failed(id: String, line: String?): KeptBook = items[id]?.let { copy(items = items + (id to it.copy(failure = line))) } ?: this

    // Whether something other than a group just removed still keeps [id].
    private fun holds(id: String) = id in alone || groups.values.any { id in it.members }

    private fun drop(ids: Set<String>) = copy(items = items - ids, groups = groups.filterValues { it.members.isNotEmpty() })
}
