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
    val order = groups.keys.sortedWith(
        compareBy<String> { IndexLetters.indexOf(it).let { at -> if (at < 0) Int.MAX_VALUE else at } }.thenBy { it },
    )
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
    onSeek: ((String) -> Unit)? = null,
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
 * not read yet is handed to [onSeek], and the list scrolls there once it arrives, or to the
 * next letter that has something if the list ends without it.
 */
@Composable
fun <T> LetterIndex(list: Lettered<T>, onSeek: ((String) -> Unit)?, modifier: Modifier, scrollTo: (Int) -> Unit) {
    val seeking = onSeek != null && !list.complete
    var wanted by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(list, wanted) {
        val letter = wanted ?: return@LaunchedEffect
        val found = if (letter in list.letters) letter else if (list.complete) nearestLetter(letter, list.letters) else return@LaunchedEffect
        found?.let { scrollTo(list.rowOf(it)) }
        wanted = null
    }
    val present = if (seeking) AllLetters else list.letters
    if (present.isEmpty()) return
    AlphabetScrubber(present, modifier) { letter ->
        if (letter in list.letters || onSeek == null) {
            wanted = null
            list.rowOf(letter).takeIf { it >= 0 }?.let(scrollTo)
        } else {
            wanted = letter
            onSeek(letter)
        }
    }
}

private val AllLetters = IndexLetters.map { it.toString() }.toSet()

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
