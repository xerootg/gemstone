package io.github.xerootg.zunelauncher.music

import io.github.xerootg.zunelauncher.media.Album
import io.github.xerootg.zunelauncher.media.Playable
import io.github.xerootg.zunelauncher.media.RepeatMode
import io.github.xerootg.zunelauncher.media.Track
import java.util.Locale
import kotlin.math.sign

// The small decisions behind the music screens, kept free of Android so they can be tested.

/** Minutes and seconds, with hours only when there are any: 3:07, 1:02:45. */
fun formatTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    val h = seconds / 3600
    val m = seconds / 60 % 60
    val s = seconds % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
}

/** Time left in the track, as a negative: -2:41. */
fun formatRemaining(positionMs: Long, durationMs: Long): String =
    "-" + formatTime((durationMs - positionMs).coerceAtLeast(0))

/** How far through the track the progress line is filled, 0..1. */
fun progressOf(positionMs: Long, durationMs: Long): Float =
    if (durationMs <= 0) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)

/** Where a drag along the progress line asks to seek to. */
fun seekTarget(fraction: Float, durationMs: Long): Long = (fraction.coerceIn(0f, 1f) * durationMs.coerceAtLeast(0)).toLong()

/** What is playing, in one short line: artist and title. */
fun nowPlayingLine(item: Playable): String =
    listOf(item.subtitle, item.title).filter { it.isNotBlank() }.joinToString(" – ")

/** The line over the song list: which track of how many. */
fun positionLine(index: Int, size: Int): String = if (size == 0 || index < 0) "" else "${index + 1} of $size"

/** What a press on the repeat button changes to: off, then all, then one, then off again. */
fun nextRepeat(mode: RepeatMode): RepeatMode = when (mode) {
    RepeatMode.Off -> RepeatMode.All
    RepeatMode.All -> RepeatMode.One
    RepeatMode.One -> RepeatMode.Off
}

/** The albums that hold at least one of [tracks], in the albums' own order. */
fun albumsHolding(albums: List<Album>, tracks: List<Track>): List<Album> {
    val ids = tracks.mapNotNullTo(HashSet()) { it.albumId }
    return albums.filter { it.id in ids }
}

/** One cover per album among [tracks], in the order the albums first appear, at most [limit]. */
fun coversOf(tracks: List<Track>, limit: Int = 10): List<String?> =
    tracks.distinctBy { it.albumId ?: it.id }.take(limit).map { it.artwork }

/** "1 song", "12 songs". */
fun countOf(count: Int, one: String, many: String): String = "$count ${if (count == 1) one else many}"

/**
 * Which way the art strip travels when the song changes from queue place [from] to [to] in a
 * queue of [size]: 1 toward next, -1 toward previous. Stepping off either end onto the other
 * (repeat all, or a swipe past the end) counts as one step, not a run across the whole queue.
 */
fun stripDirection(from: Int, to: Int, size: Int): Int = when {
    size > 2 && from == size - 1 && to == 0 -> 1
    size > 2 && from == 0 && to == size - 1 -> -1
    else -> (to - from).sign
}

/**
 * The item the art strip shows at queue place [k]. Past either end it shows the other end only
 * when the whole queue repeats, because that is where a swipe would lead.
 */
fun <T> stripItem(queue: List<T>, k: Int, repeat: RepeatMode): T? = when {
    k in queue.indices -> queue[k]
    repeat == RepeatMode.All && queue.size > 1 -> queue[(k % queue.size + queue.size) % queue.size]
    else -> null
}

/**
 * The queue item that swiping the art toward [direction] (1 next, -1 previous) leads to, or
 * null when it leads nowhere. Past either end it wraps round only when the whole queue repeats.
 */
fun skipTarget(direction: Int, index: Int, size: Int, repeat: RepeatMode): Int? {
    if (direction == 0 || index !in 0 until size) return null
    val target = index + direction.sign
    val wrapped = when {
        target in 0 until size -> target
        repeat == RepeatMode.All -> (target + size) % size
        else -> return null
    }
    return wrapped.takeIf { it != index }
}

/**
 * How now playing shares out the height a tall screen has beyond its canvas. [top] opens above
 * the artist's name and moves the text, cover and title down together; [bottom] opens between
 * the up-next lines and the controls, which so end up at the foot of the screen. Two fifths
 * above and three below leaves the block a little above the middle of the room, where the eye
 * expects the middle to be, without a gap under the back button that reads as a hole.
 */
data class SpareShare(val top: Float, val bottom: Float)

fun shareSpareHeight(spare: Float): SpareShare {
    val room = spare.coerceAtLeast(0f)
    val top = room * 2f / 5f
    return SpareShare(top, room - top)
}

/** How long the transport over now playing stays up after the last touch on it. */
const val TransportHideMs = 3_000L

/**
 * Whether the transport goes away by itself once [TransportHideMs] pass without a touch. Never
 * while a finger is on the screen, so a held button does not vanish from under it; playing or
 * paused makes no difference, since it only stands in the way of the page under it.
 */
fun transportHidesItself(open: Boolean, held: Boolean): Boolean = open && !held
