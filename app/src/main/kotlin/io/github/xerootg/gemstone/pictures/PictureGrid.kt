package io.github.xerootg.gemstone.pictures

import io.github.xerootg.gemstone.ui.GemList
import io.github.xerootg.gemstone.ui.ListLead
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import io.github.xerootg.gemstone.ui.gemUnits

/** Where the grid starts under the top of its area, the line above it keeping its room. */
internal const val GridTop = 45f

/** How near the end, in rows, the grid asks for more. */
private const val AheadRows = 4

/**
 * A grid of [count] tiles two across, 272 units wide, in the list frame: [line] (the one line a
 * grid shows when it is empty, cannot be read or is sharing), whose room stays whether or not
 * there is a line so the grid never jumps, then the tiles from [GridTop] down. While [loading] it
 * shows the loading line alone, and the tiles fade in as they arrive. [onNearEnd] is asked
 * whenever the last rows come into view, for a list read a page at a time.
 */
@Composable
fun PictureGrid(count: Int, line: (@Composable () -> Unit)?, loading: Boolean = false, onNearEnd: () -> Unit = {}, tile: @Composable (Int) -> Unit) {
    val list = rememberLazyListState()
    val rows = (count + 1) / 2
    val nearEnd by rememberUpdatedState(onNearEnd)
    LaunchedEffect(list, rows) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            // The first item is the line's room, so a row's item is its index plus one.
            if (last >= rows - AheadRows) nearEnd()
        }
    }
    GemList(state = list, loading = loading) {
        if (loading) return@GemList
        item(key = "line") {
            // A long line (a reason that wraps) pushes the grid down rather than running into it.
            Box(Modifier.fillMaxWidth().heightIn(min = gemUnits(GridTop - ListLead))) { line?.invoke() }
        }
        items(rows, key = { it }) { row ->
            Row {
                tile(row * 2)
                if (row * 2 + 1 < count) tile(row * 2 + 1)
            }
        }
    }
}
