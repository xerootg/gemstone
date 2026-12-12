package io.github.xerootg.gemstone.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.filter

/** A row of an alphabetical list: the letter marker in front of a group, or one item. */
sealed interface LetterRow<out T> {
    /** Text, because lazy list keys have to survive being saved with the screen's state. */
    val key: String

    data class Header(val letter: String) : LetterRow<Nothing> {
        override val key get() = "letter:$letter"
    }

    data class Item<T>(val item: T, override val key: String) : LetterRow<T>
}

/**
 * An alphabetical list cut into letter groups, with the items in the order they are shown.
 * [complete] is false while a list read a page at a time has more to come, so letters not
 * seen yet may still be on their way.
 */
class Lettered<T>(val rows: List<LetterRow<T>>, val complete: Boolean = true) {
    val ordered: List<T> = rows.filterIsInstance<LetterRow.Item<T>>().map { it.item }
    val letters: Set<String> = rows.filterIsInstance<LetterRow.Header>().map { it.letter }.toSet()

    fun rowOf(letter: String): Int = rows.indexOfFirst { it is LetterRow.Header && it.letter == letter }
}

/**
 * Groups an alphabetical list under letter markers. Every letter appears once, in index order,
 * even where the sort scattered a letter's names (symbols sort on both sides of the letters);
 * within a group the given order is kept. Keys must be unique, as lazy lists require.
 */
fun <T> lettered(items: List<T>, name: (T) -> String, complete: Boolean = true, key: (T) -> String): Lettered<T> {
    val groups = items.groupBy { groupLetter(name(it)) }
    val order = groups.keys.sortedBy { IndexLetters.indexOf(it) }
    return Lettered(
        order.flatMap { letter ->
            listOf(LetterRow.Header(letter)) + groups.getValue(letter).map { LetterRow.Item(it, key(it)) }
        },
        complete,
    )
}

/** Whether [list] is still on its way: not read yet, or read a page at a time with nothing yet but more to come. */
fun stillComing(list: Lettered<*>?): Boolean = list == null || (list.rows.isEmpty() && !list.complete)

/** [line] once [list] has turned out to hold nothing, otherwise none. */
fun emptyLine(list: Lettered<*>?, line: String?): String? = line.takeIf { list != null && list.complete && list.rows.isEmpty() }

/**
 * An alphabetical list with letter markers between the groups and the index down the right
 * edge, in the list frame ([GemList]). [list] is null while it is being read, and a list read a
 * page at a time that has nothing yet but more to come is still loading too: the loading line
 * stands in, and the rows fade in as they arrive. [empty] is the line when there turns out to be
 * nothing. A list read a page at a time passes [onNearEnd], which is called whenever the last
 * rows come into view, to read the next page, and [onSeek], which is asked to read on to a
 * letter the index was touched at but the list has not reached; see [LetterIndex]. [marker] is
 * the markers' shape, as tall as the list's rows.
 */
@Composable
fun <T> LetteredList(
    list: Lettered<T>?,
    modifier: Modifier = Modifier,
    marker: MarkerShape = MarkerShape.Row,
    empty: String? = null,
    onNearEnd: (() -> Unit)? = null,
    onSeek: (suspend (String) -> Seek)? = null,
    row: @Composable (item: T) -> Unit,
) {
    val state = rememberLazyListState()
    val rows = list?.rows.orEmpty()
    if (onNearEnd != null) NearEnd(state::lastVisibleIndex, rows.size, onNearEnd)
    Box(modifier.fillMaxSize()) {
        GemList(
            state = state,
            loading = stillComing(list),
            empty = emptyLine(list, empty),
            index = true,
        ) {
            items(rows, key = { it.key }) { entry ->
                when (entry) {
                    is LetterRow.Header -> LetterMarker(entry.letter, marker)
                    is LetterRow.Item -> row(entry.item)
                }
            }
        }
        if (list != null) LetterIndex(list, onSeek, Modifier.align(Alignment.CenterEnd).padding(bottom = listFoot()), state::requestScrollToItem)
    }
}

/**
 * The index for [list], scrolling with [scrollTo] to the row of the letter touched. While a
 * paged list is incomplete every letter is offered, since any may still be on its way; one
 * not read yet is handed to [onSeek] until it is settled (see [seekUntilSettled]), and the list
 * scrolls there once it arrives (see [landing]). A later touch, or the index leaving, stops
 * waiting for the earlier one.
 */
@Composable
fun <T> LetterIndex(list: Lettered<T>, onSeek: (suspend (String) -> Seek)?, modifier: Modifier, scrollTo: (Int) -> Unit) {
    val seeking = onSeek != null && !list.complete
    val currentSeek by rememberUpdatedState(onSeek)
    var wanted by remember { mutableStateOf<String?>(null) }
    // What the seek for [wanted] settled on; null while it is still reading.
    var found by remember { mutableStateOf<Seek?>(null) }
    LaunchedEffect(wanted) {
        val letter = wanted ?: return@LaunchedEffect
        val seek = currentSeek ?: return@LaunchedEffect
        val result = seekUntilSettled(letter, seek)
        // A touch made since may not have stopped this one yet; its answer is not for it.
        if (wanted == letter) found = result
    }
    LaunchedEffect(list, wanted, found) {
        val letter = wanted ?: return@LaunchedEffect
        val land = landing(letter, list, found) ?: return@LaunchedEffect
        land.letter?.let { scrollTo(list.rowOf(it)) }
        wanted = null
    }
    val present = if (seeking) AllLetters else list.letters
    if (present.isEmpty()) return
    AlphabetScrubber(present, modifier) { letter ->
        if (letter in list.letters || onSeek == null) {
            wanted = null
            list.rowOf(letter).takeIf { it >= 0 }?.let(scrollTo)
        } else {
            found = null
            wanted = letter
        }
    }
}

/** What a seek for a letter the list has not reached yet came to. */
enum class Seek {
    /** Something filed under the letter is in. */
    Found,

    /** The list was read to its end and nothing is filed under the letter. */
    Absent,

    /** The seek stopped short of settling it; the letter may still be further on. */
    NotYet,
}

/**
 * Asks [seek] for [letter] again for as long as it stops short, so one touch reads on until the
 * letter turns up or the list ends, each read still bounded and cancellable between seeks.
 */
internal suspend fun seekUntilSettled(letter: String, seek: suspend (String) -> Seek): Seek {
    while (true) {
        val result = seek(letter)
        if (result != Seek.NotYet) return result
    }
}

private val AllLetters = IndexLetters.map { it.toString() }.toSet()

/** Where a touch lands: on [letter], or nowhere when the list has nothing at all. */
@JvmInline
internal value class Landing(val letter: String?)

/**
 * Where a touch at [letter] lands in [list] as read so far, or null while that is still to be
 * waited for. It lands on its own letter once that is in. Until then it waits while the seek is
 * reading ([found] null) or has found the letter and the list has yet to show it; only once
 * nothing more can come for it (the list is complete, or the seek read to the end without
 * finding it) does it land on the nearest letter that has something.
 */
internal fun landing(letter: String, list: Lettered<*>, found: Seek?): Landing? = when {
    letter in list.letters -> Landing(letter)
    list.complete || found == Seek.Absent -> Landing(nearestLetter(letter, list.letters))
    else -> null
}

private fun LazyListState.lastVisibleIndex() = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0

/** How many rows from the end a paged list asks for more. */
private const val NearEndRows = 30

/**
 * Calls [onNearEnd] whenever the last visible row, read by [lastVisible], comes within a few
 * rows of the end of [count], and again each time more rows arrive while it still is.
 */
@Composable
fun NearEnd(lastVisible: () -> Int, count: Int, onNearEnd: () -> Unit) {
    val current by rememberUpdatedState(onNearEnd)
    LaunchedEffect(count) {
        snapshotFlow { lastVisible() >= count - NearEndRows }.filter { it }.collect { current() }
    }
}
