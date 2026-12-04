package io.github.xerootg.zunelauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class LetteredTest {
    private fun headers(list: Lettered<String>) = list.rows.filterIsInstance<LetterRow.Header>().map { it.letter }

    @Test
    fun groupsUnderOneTilePerLetter() {
        val list = lettered(listOf("abba", "air", "beck", "bjork"), { it }) { it }
        assertEquals(
            listOf<LetterRow<String>>(
                LetterRow.Header("A"), LetterRow.Item("abba", "abba"), LetterRow.Item("air", "air"),
                LetterRow.Header("B"), LetterRow.Item("beck", "beck"), LetterRow.Item("bjork", "bjork"),
            ),
            list.rows,
        )
        assertEquals(setOf("A", "B"), list.letters)
        assertEquals(3, list.rowOf("B"))
        assertEquals(-1, list.rowOf("Z"))
    }

    @Test
    fun symbolsSortedOnBothSidesShareOneTileAtTheTop() {
        // A plain lowercase sort puts "(intro)" before the letters and "~outro" after them.
        val list = lettered(listOf("(intro)", "air", "zero", "~outro"), { it }) { it }
        assertEquals(listOf("#", "A", "Z"), headers(list))
        assertEquals(listOf("(intro)", "~outro", "air", "zero"), list.ordered)
        // Every key is unique, as a lazy list needs.
        assertEquals(list.rows.size, list.rows.map { it.key }.toSet().size)
    }

    @Test
    fun lettersOutsideTheIndexComeLast() {
        val list = lettered(listOf("émile", "abba", "zed"), { it }) { it }
        assertEquals(listOf("A", "Z", "É"), headers(list))
    }

    @Test
    fun emptyListHasNoRows() {
        val list = lettered(emptyList<String>(), { it }) { it }
        assertEquals(emptyList<LetterRow<String>>(), list.rows)
        assertEquals(emptySet<String>(), list.letters)
    }
}
