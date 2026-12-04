package io.github.xerootg.zunelauncher.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.xerootg.zunelauncher.motion.zuneItem

/** A row of an alphabetical list: the letter tile in front of a group, or one item. */
sealed interface LetterRow<out T> {
    /** Text, because lazy list keys have to survive being saved with the screen's state. */
    val key: String

    data class Header(val letter: String) : LetterRow<Nothing> {
        override val key get() = "letter:$letter"
    }

    data class Item<T>(val item: T, override val key: String) : LetterRow<T>
}

/** An alphabetical list cut into letter groups, with the items in the order they are shown. */
class Lettered<T>(val rows: List<LetterRow<T>>) {
    val ordered: List<T> = rows.filterIsInstance<LetterRow.Item<T>>().map { it.item }
    val letters: Set<String> = rows.filterIsInstance<LetterRow.Header>().map { it.letter }.toSet()

    fun rowOf(letter: String): Int = rows.indexOfFirst { it is LetterRow.Header && it.letter == letter }
}

/**
 * Groups an alphabetical list under letter tiles. Every letter appears once, in index order,
 * even where the sort scattered a letter's names (symbols sort on both sides of the letters);
 * within a group the given order is kept. Keys must be unique, as lazy lists require.
 */
fun <T> lettered(items: List<T>, name: (T) -> String, key: (T) -> String): Lettered<T> {
    val groups = items.groupBy { groupLetter(name(it)) }
    val order = groups.keys.sortedWith(
        compareBy<String> { IndexLetters.indexOf(it).let { at -> if (at < 0) Int.MAX_VALUE else at } }.thenBy { it },
    )
    return Lettered(
        order.flatMap { letter ->
            listOf(LetterRow.Header(letter)) + groups.getValue(letter).map { LetterRow.Item(it, key(it)) }
        },
    )
}

/**
 * An alphabetical list with letter tiles between the groups and the index down the right
 * edge.
 */
@Composable
fun <T> LetteredList(
    list: Lettered<T>,
    modifier: Modifier = Modifier,
    row: @Composable (item: T, slot: Modifier) -> Unit,
) {
    val state = rememberLazyListState()
    val indexWidth = 36.dp
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize().padding(end = indexWidth),
            contentPadding = WindowInsets.navigationBars.asPaddingValues(),
        ) {
            itemsIndexed(list.rows, key = { _, it -> it.key }) { index, entry ->
                val slot = Modifier.zuneItem { index - state.firstVisibleItemIndex + 1 }
                when (entry) {
                    is LetterRow.Header -> LetterTile(entry.letter, slot.padding(start = zuneUnits(8f), top = 14.dp, bottom = 6.dp))
                    is LetterRow.Item -> row(entry.item, slot)
                }
            }
        }
        if (list.letters.isNotEmpty()) {
            AlphabetScrubber(list.letters, Modifier.align(Alignment.CenterEnd).navigationBarsPadding()) { letter ->
                val target = list.rowOf(letter)
                if (target >= 0) state.requestScrollToItem(target)
            }
        }
    }
}
