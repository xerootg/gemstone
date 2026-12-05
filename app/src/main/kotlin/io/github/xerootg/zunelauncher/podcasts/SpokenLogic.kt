package io.github.xerootg.zunelauncher.podcasts

import io.github.xerootg.zunelauncher.media.Book
import io.github.xerootg.zunelauncher.media.Chapter
import io.github.xerootg.zunelauncher.media.Episode
import io.github.xerootg.zunelauncher.media.Playable
import io.github.xerootg.zunelauncher.music.formatTime
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// The small decisions behind the podcast and audiobook pages, kept free of Android so they can be tested.

/**
 * Where the owner is in something long: "finished", "3:01:02 of 12:34:56" once started, or just
 * how long it runs; empty when nothing is known.
 */
fun placeLine(resumeMs: Long, durationMs: Long, finished: Boolean): String = when {
    finished -> "finished"
    resumeMs > 0 && durationMs > 0 -> "${formatTime(resumeMs)} of ${formatTime(durationMs)}"
    resumeMs > 0 -> "from ${formatTime(resumeMs)}"
    durationMs > 0 -> formatTime(durationMs)
    else -> ""
}

/** A book's line on a row: who wrote it, and where the owner is in it. */
fun bookLine(book: Book): String = joined(book.author, placeLine(book.resumeMs, book.durationMs, book.finished))

/** An episode's line on a row: when it came out, and where the owner is in it. */
fun episodeLine(episode: Episode, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
    joined(dateLine(episode.publishedMs, zone, locale), placeLine(episode.resumeMs, episode.durationMs, episode.finished))

/** A day in words, "15 june 2012", or nothing when it is not known. */
fun dateLine(ms: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
    if (ms <= 0) "" else DateTimeFormatter.ofPattern("d MMMM yyyy", locale).format(Instant.ofEpochMilli(ms).atZone(zone)).lowercase(locale)

/** Where playing something starts when the owner does not say: where they left it. */
fun resumeOf(item: Playable): Long = when (item) {
    is Book -> item.resumeMs
    is Episode -> item.resumeMs
    else -> 0
}

/**
 * What a podcast's play button queues from its list, newest first: the episodes not heard to the
 * end, from the newest on down, so the latest is next and those already heard are passed over,
 * never played again; just the newest when all were heard.
 */
fun unheard(episodes: List<Episode>): List<Episode> = episodes.filterNot(Episode::finished).ifEmpty { episodes.take(1) }

/** The chapter playing at [positionMs]: the last to start at or before it; -1 when there are none. */
fun chapterAt(chapters: List<Chapter>, positionMs: Long): Int =
    chapters.indexOfLast { it.startMs <= positionMs }.takeIf { it >= 0 } ?: if (chapters.isEmpty()) -1 else 0

/** The line over a book's chapters on now playing: which chapter of how many. */
fun chapterLine(index: Int, size: Int): String = if (size == 0 || index < 0) "" else "chapter ${index + 1} of $size"

/** A chapter's line: where it starts in the book, and how long it runs. */
fun chapterDetail(chapter: Chapter): String =
    joined("from ${formatTime(chapter.startMs)}", formatTime((chapter.endMs - chapter.startMs).coerceAtLeast(0)))

internal fun joined(vararg parts: String) = parts.filter { it.isNotEmpty() }.joinToString(" · ")
