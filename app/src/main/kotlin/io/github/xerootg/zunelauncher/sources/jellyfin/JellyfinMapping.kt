package io.github.xerootg.zunelauncher.sources.jellyfin

import io.github.xerootg.zunelauncher.media.LateAddress
import io.github.xerootg.zunelauncher.media.LocalLibrary
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.Series
import io.github.xerootg.zunelauncher.media.Shelf
import io.github.xerootg.zunelauncher.media.Video
import io.github.xerootg.zunelauncher.sources.plainText

/**
 * Turns Jellyfin's items into this app's. Videos get a [LateAddress] in place of a stream
 * address, and pictures an art address naming the item and its picture's tag (which changes
 * when the picture does, so a new one is not hidden behind a cached old one).
 *
 * A season's key carries its show's id before its own, since the episode list is asked of the
 * show: `show/season`.
 *
 * Films and shows keep the server's sort name, since their lists come in that order and must be
 * filed by the same name; seasons and episodes come in their own order, so theirs is not needed.
 */
internal class JellyfinMapping(private val source: String) {
    fun film(item: Item): Video {
        val id = MediaId(source, MediaId.Kind.Video, item.id)
        val year = item.productionYear?.takeIf { it > 0 }?.toString().orEmpty()
        val title = nameOf(item)
        return Video(
            id = id,
            title = title,
            durationMs = msOf(item.runTimeTicks),
            artwork = art(item.id, item.imageTags[PRIMARY]),
            uri = LateAddress.media(id),
            shelf = Shelf.Films,
            line = year,
            resumeMs = resumeOf(item),
            sortName = LocalLibrary.clean(item.sortName) ?: title,
            overview = plainText(item.overview.orEmpty()),
        )
    }

    fun episode(item: Item): Video {
        val id = MediaId(source, MediaId.Kind.Video, item.id)
        return Video(
            id = id,
            title = nameOf(item),
            durationMs = msOf(item.runTimeTicks),
            // An episode without a still of its own shows its show's poster.
            artwork = art(item.id, item.imageTags[PRIMARY]) ?: item.seriesId?.let { art(it, item.seriesPrimaryImageTag) },
            uri = LateAddress.media(id),
            shelf = Shelf.Television,
            subtitle = LocalLibrary.clean(item.seriesName).orEmpty(),
            line = item.indexNumber?.let { "episode $it" }.orEmpty(),
            resumeMs = resumeOf(item),
            overview = plainText(item.overview.orEmpty()),
        )
    }

    fun show(item: Item): Series {
        val title = nameOf(item)
        return Series(
            id = MediaId(source, MediaId.Kind.Show, item.id),
            title = title,
            line = item.productionYear?.takeIf { it > 0 }?.toString().orEmpty(),
            artwork = art(item.id, item.imageTags[PRIMARY]),
            sortName = LocalLibrary.clean(item.sortName) ?: title,
        )
    }

    fun season(show: String, item: Item) = Series(
        id = MediaId(source, MediaId.Kind.Season, "$show/${item.id}"),
        title = nameOf(item),
        line = item.childCount?.let { if (it == 1) "1 episode" else "$it episodes" }.orEmpty(),
        artwork = art(item.id, item.imageTags[PRIMARY]) ?: art(show, item.seriesPrimaryImageTag),
    )

    private fun nameOf(item: Item) = LocalLibrary.clean(item.name) ?: LocalLibrary.UNKNOWN

    // No tag means no picture: asking would only bring back an error.
    private fun art(id: String, tag: String?) = tag?.takeIf { it.isNotBlank() }?.let { LateAddress.art(source, "$id/$it") }

    companion object {
        const val PRIMARY = "Primary"

        /** The API counts time in ticks of a ten-thousandth of a millisecond. */
        const val TICKS_PER_MS = 10_000L

        fun msOf(ticks: Long?): Long = (ticks ?: 0).coerceAtLeast(0) / TICKS_PER_MS

        /** Where the owner left off, or zero when it was watched to the end or never started. */
        fun resumeOf(item: Item): Long = item.userData?.takeUnless { it.played }?.let { msOf(it.playbackPositionTicks) } ?: 0

        /** A season's key split into its show's id and its own; null for a key that is not one. */
        fun seasonKey(key: String): Pair<String, String>? {
            val at = key.indexOf('/')
            if (at <= 0 || at == key.lastIndex) return null
            return key.substring(0, at) to key.substring(at + 1)
        }
    }
}
