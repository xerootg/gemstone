package io.github.xerootg.zunelauncher.music

import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.MediaSource
import io.github.xerootg.zunelauncher.media.Playable
import io.github.xerootg.zunelauncher.media.Playback
import io.github.xerootg.zunelauncher.motion.Away
import io.github.xerootg.zunelauncher.motion.HoldTiming
import io.github.xerootg.zunelauncher.motion.Move
import io.github.xerootg.zunelauncher.motion.Moves
import io.github.xerootg.zunelauncher.motion.Settle
import io.github.xerootg.zunelauncher.motion.zuneMotion
import io.github.xerootg.zunelauncher.ui.LocalOverlay
import io.github.xerootg.zunelauncher.ui.MenuAction
import io.github.xerootg.zunelauncher.ui.OverlayState
import io.github.xerootg.zunelauncher.ui.PageHeader
import io.github.xerootg.zunelauncher.ui.ZuneText
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.zuneUnits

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
 * down, take it out of the queue, or like or dislike it.
 */
@Composable
fun NowPlayingListScreen(app: ZuneApp) {
    val playback = app.playback
    val current by playback.current.collectAsState()
    val queue by playback.queue.collectAsState()
    val index by playback.currentIndex.collectAsState()
    val overlay = LocalOverlay.current
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (index - 1).coerceAtLeast(0))
    Box(Modifier.fillMaxSize()) {
        PageHeader(current?.title?.lowercase() ?: "now playing")
        ZuneText(
            positionLine(index, queue.size),
            ZuneType.Title,
            Modifier.padding(start = zuneUnits(52f), top = zuneUnits(70f)).width(zuneUnits(220f)).zuneMotion(ListMoves),
        )
        HoldTiming {
            LazyColumn(
                Modifier.fillMaxSize().padding(top = zuneUnits(116f)).zuneMotion(ListMoves),
                state = list,
                contentPadding = WindowInsets.navigationBars.asPaddingValues(),
            ) {
                // The same song can be queued twice, so its place is part of its key.
                itemsIndexed(queue, key = { at, item -> "$at|${item.id.encoded}" }) { at, item ->
                    SongRow(
                        title = item.title,
                        detail = item.subtitle,
                        number = (at + 1).toString(),
                        highlight = at == index,
                        onLongClick = { queueMenu(overlay, playback, app.library, app.ratingSaver, item, at, queue.size) },
                        onClick = { playback.skipTo(at) },
                    )
                }
            }
        }
    }
}

private fun queueMenu(
    overlay: OverlayState,
    playback: Playback,
    library: MediaSource,
    saver: RatingSaver,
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
        ) + ratingActions(library, saver, overlay, item),
    )
}
