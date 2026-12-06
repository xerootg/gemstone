package io.github.xerootg.gemstone.music

import io.github.xerootg.gemstone.ui.hangFrom
import io.github.xerootg.gemstone.ui.scrollBar
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.media.Chapter
import io.github.xerootg.gemstone.media.MediaId
import io.github.xerootg.gemstone.media.MediaSource
import io.github.xerootg.gemstone.media.Playable
import io.github.xerootg.gemstone.media.Playback
import io.github.xerootg.gemstone.motion.Away
import io.github.xerootg.gemstone.motion.HoldTiming
import io.github.xerootg.gemstone.motion.Move
import io.github.xerootg.gemstone.motion.Moves
import io.github.xerootg.gemstone.motion.Settle
import io.github.xerootg.gemstone.motion.gemMotion
import io.github.xerootg.gemstone.podcasts.chapterAt
import io.github.xerootg.gemstone.podcasts.chapterDetail
import io.github.xerootg.gemstone.podcasts.chapterLine
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.MenuAction
import io.github.xerootg.gemstone.ui.OverlayState
import io.github.xerootg.gemstone.ui.PageHeader
import io.github.xerootg.gemstone.ui.RunOut
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.gemUnits

// The list grows out of the lower left, small and deep, and shrinks back there on the way out.
private val ListMoves = Moves(
    enterForward = Move(Away(x = -100f, y = 300f, z = 200f, scale = 0.2f), Settle.Standard),
    exitForward = Move(Away(z = -200f), Settle.Standard),
    enterBack = Move(Away(z = -200f), Settle.Soft),
    exitBack = Move(Away(x = -100f, y = 300f, z = 300f, scale = 0.4f), Settle.Firm),
)

/**
 * The song list of now playing: the queue in order, with the current song marked. Its header
 * is the song title grown large. Tapping a song plays it; holding one offers to move it up or
 * down, take it out of the queue, start a mix from it, or like or dislike it. For a book with chapters queued alone it lists the
 * chapters instead, the one playing marked, and tapping one goes there; with more queued the
 * queue is what there is to move about in, so it stays.
 */
@Composable
fun NowPlayingListScreen(app: GemApp) {
    val playback = app.playback
    val current by playback.current.collectAsState()
    val queue by playback.queue.collectAsState()
    // Only books have chapters, so nothing is asked for anything else.
    val book = current?.id?.takeIf { it.kind == MediaId.Kind.Book && queue.size <= 1 }
    // The answer is kept with the book it is for: while another book's chapters load, the last
    // answer is still held and must not be shown, nor tapped, under the new title.
    val chapters = rememberMedia(app.library, book) { book to book?.let { chapters(it) }.orEmpty() }
        ?.takeIf { (forBook, _) -> forBook == book }?.second
    Box(Modifier.fillMaxSize()) {
        PageHeader(current?.title?.lowercase() ?: "now playing")
        when {
            book == null -> QueueList(app, playback)
            // A moment while the chapters come, rather than the queue shown and then swapped away.
            chapters == null -> Unit
            chapters.isEmpty() -> QueueList(app, playback)
            else -> ChapterList(playback, chapters)
        }
    }
}

@Composable
private fun navigationBottom() = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

/** The chapters of the book playing, the one at the player's place marked; tapping one moves there. */
@Composable
private fun ChapterList(playback: Playback, chapters: List<Chapter>) {
    // The place ticks several times a second, but the list need only change when the chapter
    // does, so the chapter is read from the place and only a new one recomposes the list.
    val position = playback.positionMs.collectAsState()
    val at by remember(chapters) { derivedStateOf { chapterAt(chapters, position.value) } }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (at - 1).coerceAtLeast(0))
    GemText(
        chapterLine(at, chapters.size),
        GemType.Title,
        Modifier.padding(start = gemUnits(52f)).width(gemUnits(220f)).hangFrom(70f, GemType.Title).gemMotion(ListMoves),
    )
    HoldTiming {
        LazyColumn(
            Modifier.fillMaxSize().padding(top = gemUnits(116f)).gemMotion(ListMoves).scrollBar(list),
            state = list,
            contentPadding = PaddingValues(bottom = navigationBottom() + gemUnits(RunOut)),
        ) {
            itemsIndexed(chapters, key = { index, _ -> index }) { index, chapter ->
                SongRow(
                    title = chapter.title,
                    detail = chapterDetail(chapter),
                    number = (index + 1).toString(),
                    highlight = index == at,
                    onLongClick = null,
                    onClick = { playback.seek(chapter.startMs) },
                )
            }
        }
    }
}

/** The queue in order, the current item marked. */
@Composable
private fun QueueList(app: GemApp, playback: Playback) {
    val queue by playback.queue.collectAsState()
    val index by playback.currentIndex.collectAsState()
    val overlay = LocalOverlay.current
    // A mix started here replaces the queue this list shows; the page stays where it is.
    val mix = rememberMixActions(app) { playback.play(it) }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (index - 1).coerceAtLeast(0))
    GemText(
        positionLine(index, queue.size),
        GemType.Title,
        Modifier.padding(start = gemUnits(52f)).width(gemUnits(220f)).hangFrom(70f, GemType.Title).gemMotion(ListMoves),
    )
    HoldTiming {
        LazyColumn(
            Modifier.fillMaxSize().padding(top = gemUnits(116f)).gemMotion(ListMoves).scrollBar(list),
            state = list,
            contentPadding = PaddingValues(bottom = navigationBottom() + gemUnits(RunOut)),
        ) {
            // The same song can be queued twice, so its place is part of its key.
            itemsIndexed(queue, key = { at, item -> "$at|${item.id.encoded}" }) { at, item ->
                SongRow(
                    title = item.title,
                    detail = item.subtitle,
                    number = (at + 1).toString(),
                    highlight = at == index,
                    onLongClick = { queueMenu(overlay, playback, app.library, app.ratingSaver, mix, item, at, queue.size) },
                    onClick = { playback.skipTo(at) },
                )
            }
        }
    }
}

private fun queueMenu(
    overlay: OverlayState,
    playback: Playback,
    library: MediaSource,
    saver: RatingSaver,
    mix: MixActions,
    item: Playable,
    at: Int,
    size: Int,
) {
    overlay.show(
        item.title,
        listOf(
            MenuAction("move up", blocked = if (at == 0) "it is first; move another song above it to use this" else null) {
                playback.move(at, at - 1)
            },
            MenuAction("move down", blocked = if (at == size - 1) "it is last; move another song below it to use this" else null) {
                playback.move(at, at + 1)
            },
            MenuAction("remove from queue") { playback.removeFromQueue(at) },
            mix.songEntry(item),
        ) + ratingActions(library, saver, overlay, item),
    )
}
