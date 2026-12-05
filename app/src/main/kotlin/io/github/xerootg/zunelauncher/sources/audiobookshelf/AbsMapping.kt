package io.github.xerootg.zunelauncher.sources.audiobookshelf

import io.github.xerootg.zunelauncher.media.Book
import io.github.xerootg.zunelauncher.media.Chapter
import io.github.xerootg.zunelauncher.media.Episode
import io.github.xerootg.zunelauncher.media.LateAddress
import io.github.xerootg.zunelauncher.media.LocalLibrary
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.Podcast
import kotlin.math.roundToLong

/**
 * Turns Audiobookshelf's items into this app's. Books and episodes get a [LateAddress] in place
 * of a stream address, and covers an art address naming the library item, since the server
 * serves a cover per item. A podcast's episodes share its cover.
 *
 * An episode's key carries its podcast's id before its own, since playing it and reading its
 * place are asked of the podcast: `podcast/episode`.
 *
 * [ignorePrefix] follows the server's own setting for how it sorts titles, so a list read a page
 * at a time is filed by the same name the server put it in order by.
 */
internal class AbsMapping(private val source: String) {
    fun book(item: LibraryItem, places: Places, ignorePrefix: Boolean): Book {
        val id = MediaId(source, MediaId.Kind.Book, item.id)
        val meta = item.media?.metadata
        val title = titleOf(meta)
        val place = places[item.id]
        return Book(
            id = id,
            title = title,
            author = LocalLibrary.clean(meta?.authorName) ?: LocalLibrary.UNKNOWN,
            narrator = LocalLibrary.clean(meta?.narratorName).orEmpty(),
            durationMs = msOf(item.media?.duration),
            artwork = art(item),
            uri = LateAddress.media(id),
            resumeMs = resumeOf(place),
            finished = place?.isFinished == true,
            sortName = sortNameOf(meta, title, ignorePrefix),
        )
    }

    fun podcast(item: LibraryItem, ignorePrefix: Boolean): Podcast {
        val meta = item.media?.metadata
        val title = titleOf(meta)
        return Podcast(
            id = MediaId(source, MediaId.Kind.Podcast, item.id),
            title = title,
            author = LocalLibrary.clean(meta?.author).orEmpty(),
            episodeCount = item.media?.numEpisodes ?: item.media?.episodes?.size ?: 0,
            artwork = art(item),
            sortName = sortNameOf(meta, title, ignorePrefix),
        )
    }

    fun episode(podcast: LibraryItem, episode: AbsEpisode, places: Places): Episode {
        val key = "${podcast.id}/${episode.id}"
        val id = MediaId(source, MediaId.Kind.Episode, key)
        val place = places[key]
        return Episode(
            id = id,
            title = LocalLibrary.clean(episode.title) ?: LocalLibrary.UNKNOWN,
            show = titleOf(podcast.media?.metadata),
            publishedMs = episode.publishedAt?.coerceAtLeast(0) ?: 0,
            durationMs = msOf(episode.duration ?: episode.audioFile?.duration),
            artwork = art(podcast),
            uri = LateAddress.media(id),
            description = plainText(episode.description.orEmpty()),
            resumeMs = resumeOf(place),
            finished = place?.isFinished == true,
        )
    }

    fun chapters(item: LibraryItem): List<Chapter> = item.media?.chapters.orEmpty().mapIndexed { i, chapter ->
        Chapter(LocalLibrary.clean(chapter.title) ?: "chapter ${i + 1}", msOf(chapter.start), msOf(chapter.end))
    }

    /** The name a book or podcast is filed under, as [book] and [podcast] give it. */
    fun sortName(item: LibraryItem, ignorePrefix: Boolean): String = item.media?.metadata.let { sortNameOf(it, titleOf(it), ignorePrefix) }

    private fun titleOf(meta: Metadata?) = LocalLibrary.clean(meta?.title) ?: LocalLibrary.UNKNOWN

    // No cover on the server means none to ask for.
    private fun art(item: LibraryItem) = item.media?.coverPath?.takeIf { it.isNotBlank() }?.let { LateAddress.art(source, item.id) }

    companion object {
        fun msOf(seconds: Double?): Long = ((seconds ?: 0.0) * 1000).takeIf { it.isFinite() }?.roundToLong()?.coerceAtLeast(0) ?: 0

        /** Where the owner left off, or zero when it was heard to the end or never started. */
        fun resumeOf(place: Progress?): Long = place?.takeUnless { it.isFinished }?.let { msOf(it.currentTime) } ?: 0

        /** The name the server sorted by: with a leading "the" or "a" moved to the end when it is set to. */
        fun sortNameOf(meta: Metadata?, title: String, ignorePrefix: Boolean): String =
            if (ignorePrefix) LocalLibrary.clean(meta?.titleIgnorePrefix) ?: title else title

        /** The key [Places] files a book's or an episode's place under. */
        fun placeKey(progress: Progress): String =
            progress.episodeId?.takeIf { it.isNotBlank() }?.let { "${progress.libraryItemId}/$it" } ?: progress.libraryItemId

        /**
         * An episode's notes as plain text: the server keeps them as the feed gave them, in HTML.
         * Paragraphs and line breaks become new lines, other tags go, the common entities are
         * read, and runs of spaces close up.
         */
        fun plainText(html: String): String = html
            .replace(Regex("(?i)<br\\s*/?>|</p>|</li>|</div>"), "\n")
            .replace(Regex("<[^>]*>"), "")
            .replace(Regex("&(#\\d+|#x[0-9a-fA-F]+|[a-zA-Z]+);")) { entity(it.groupValues[1]) ?: it.value }
            .lines()
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")

        private fun entity(name: String): String? = when {
            name.startsWith("#x") || name.startsWith("#X") -> name.drop(2).toIntOrNull(16)?.let(::codePoint)
            name.startsWith("#") -> name.drop(1).toIntOrNull()?.let(::codePoint)
            else -> NAMED[name]
        }

        private fun codePoint(value: Int): String? = if (Character.isValidCodePoint(value)) String(Character.toChars(value)) else null

        private val NAMED = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "hellip" to "…", "mdash" to "—", "ndash" to "–", "rsquo" to "’", "lsquo" to "‘", "rdquo" to "”", "ldquo" to "“")
    }
}

/** Where the owner is in each book and episode, by [AbsMapping.placeKey]. */
internal typealias Places = Map<String, Progress>
