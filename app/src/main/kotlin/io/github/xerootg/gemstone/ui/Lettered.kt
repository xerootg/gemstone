package io.github.xerootg.gemstone.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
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

/**
 * An alphabetical list with letter markers between the groups and the index down the right
 * edge. A list read a page at a time passes [onNearEnd], which is called whenever the last
 * rows come into view, to read the next page, and [onSeek], which is asked to read on to a
 * letter the index was touched at but the list has not reached; see [LetterIndex]. [marker] is
 * the markers' shape, as tall as the list's rows; [topGap] is blank units above the first row.
 * After the last row the list runs on [RunOut] units, so it can scroll up clear of the edge.
 */
@Composable
fun <T> LetteredList(
    list: Lettered<T>,
    modifier: Modifier = Modifier,
    marker: MarkerShape = MarkerShape.Row,
    topGap: Float = 0f,
    onNearEnd: (() -> Unit)? = null,
    onSeek: ((String) -> Unit)? = null,
    row: @Composable (item: T) -> Unit,
) {
    val state = rememberLazyListState()
    if (onNearEnd != null) NearEnd(state::lastVisibleIndex, list.rows.size, onNearEnd)
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize().padding(end = scrubberWidth()),
            contentPadding = PaddingValues(
                top = gemUnits(topGap),
                bottom = listFoot() + gemUnits(RunOut),
            ),
        ) {
            items(list.rows, key = { it.key }) { entry ->
                when (entry) {
                    is LetterRow.Header -> LetterMarker(entry.letter, marker)
                    is LetterRow.Item -> row(entry.item)
                }
            }
        }
        LetterIndex(list, onSeek, Modifier.align(Alignment.CenterEnd).padding(bottom = listFoot()), state::requestScrollToItem)
    }
}

/**
 * The index for [list], scrolling with [scrollTo] to the row of the letter touched. While a
 * paged list is incomplete every letter is offered, since any may still be on its way; one
 * not read yet is handed to [onSeek], and the list scrolls there once it arrives (see [landing]).
 */
@Composable
fun <T> LetterIndex(list: Lettered<T>, onSeek: ((String) -> Unit)?, modifier: Modifier, scrollTo: (Int) -> Unit) {
    val seeking = onSeek != null && !list.complete
    var wanted by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(list, wanted) {
        val letter = wanted ?: return@LaunchedEffect
        if (letter !in list.letters && !list.complete && !readPast(letter, list.letters)) return@LaunchedEffect
        landing(letter, list.letters)?.let { scrollTo(list.rowOf(it)) }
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

/**
 * Where a touch at [letter] lands among the [letters] read: itself, else the nearest one that
 * has something. Asked once the letter has arrived, the list has ended, or the reads have gone
 * past it ([readPast]), which is also where a seek stops reading. A name that sorts out of place
 * (an accented title after Z) can still bring its letter in later; until then the touch lands
 * on the next letter rather than waiting on a read that is not coming.
 */
internal fun landing(letter: String, letters: Set<String>): String? =
    if (letter in letters) letter else nearestLetter(letter, letters)

/** Whether the [letters] read include one after [letter], so names under it in place are all in. */
internal fun readPast(letter: String, letters: Set<String>): Boolean =
    letters.any { IndexLetters.indexOf(it) > IndexLetters.indexOf(letter) }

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
