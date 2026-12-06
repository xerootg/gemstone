package io.github.xerootg.zunelauncher.pictures

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import io.github.xerootg.zunelauncher.motion.Away
import io.github.xerootg.zunelauncher.motion.Move
import io.github.xerootg.zunelauncher.motion.Moves
import io.github.xerootg.zunelauncher.motion.Settle
import io.github.xerootg.zunelauncher.music.ListGap
import io.github.xerootg.zunelauncher.ui.RunOut
import io.github.xerootg.zunelauncher.ui.listFoot
import io.github.xerootg.zunelauncher.ui.scrollBar
import io.github.xerootg.zunelauncher.ui.zuneUnits

/**
 * How a pictures grid moves with its page, more gently than other content: in from behind with a
 * softer settle, out toward the viewer or dropping back with a firmer one, and returning from in
 * front, all in depth and without rising or sinking.
 */
val GridMoves = Moves(
    enterForward = Move(Away(z = 300f), Settle(40)),
    exitForward = Move(Away(z = -300f), Settle.Firm),
    enterBack = Move(Away(z = -200f), Settle(40)),
    exitBack = Move(Away(z = 200f), Settle.Firm),
)

/** Where the grid starts under the top of its area, the line above it keeping its room. */
private const val GridTop = 45f

/** How near the end, in rows, the grid asks for more. */
private const val AheadRows = 4

/**
 * A grid of [count] tiles two across, 272 units wide: a [ListGap] gap, then [line] (the one line a
 * grid shows when it is loading, empty, cannot be read or is sharing), whose room stays whether or
 * not there is a line so the grid never jumps, then the tiles from [GridTop] down, and room after
 * the last row for it to scroll clear of the bottom edge. [onNearEnd] is asked whenever the last
 * rows come into view, for a list read a page at a time.
 */
@Composable
fun PictureGrid(count: Int, line: (@Composable () -> Unit)?, onNearEnd: () -> Unit = {}, tile: @Composable (Int) -> Unit) {
    val list = rememberLazyListState()
    val rows = (count + 1) / 2
    val nearEnd by rememberUpdatedState(onNearEnd)
    LaunchedEffect(list, rows) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            // The first item is the line's room, so a row's item is its index plus one.
            if (last >= rows - AheadRows) nearEnd()
        }
    }
    LazyColumn(
        Modifier.fillMaxSize().scrollBar(list),
        list,
        contentPadding = PaddingValues(bottom = listFoot() + zuneUnits(RunOut)),
    ) {
        item(key = "line") {
            // A long line (a reason that wraps) pushes the grid down rather than running into it.
            Box(Modifier.fillMaxWidth().heightIn(min = zuneUnits(GridTop))) {
                if (line != null) Box(Modifier.padding(top = zuneUnits(ListGap))) { line() }
            }
        }
        items(rows, key = { it }) { row ->
            Row {
                tile(row * 2)
                if (row * 2 + 1 < count) tile(row * 2 + 1)
            }
        }
    }
}
