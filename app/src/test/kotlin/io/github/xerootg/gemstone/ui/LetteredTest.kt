package io.github.xerootg.gemstone.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LetteredTest {
    @Test
    fun aTouchOnALetterReadPastLandsOnTheNextRatherThanWaiting() {
        // Only an accented E title, which sorts after Z and is not read yet; F is in.
        val read = setOf("A", "F")
        assertTrue(readPast("E", read))
        assertEquals("F", landing("E", read))
        // Once it arrives, its own letter.
        assertEquals("E", landing("E", read + "E"))
        // Not read past yet: the touch waits for the seek.
        assertFalse(readPast("M", read))
    }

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
    fun accentedNamesFileUnderTheirPlainLetterAndOtherAlphabetsUnderHash() {
        // A plain sort puts "émile" after "zed"; it still files under E, which the index reaches.
        val list = lettered(listOf("abba", "eve", "zed", "émile", "Ølstykke", "Ωmega"), { it }) { it }
        assertEquals(listOf("#", "A", "E", "Z"), headers(list))
        assertEquals(listOf("Ølstykke", "Ωmega", "abba", "eve", "émile", "zed"), list.ordered)
        assertEquals(list.letters, list.letters.filter { it in IndexLetters }.toSet())
    }

    @Test
    fun emptyListHasNoRows() {
        val list = lettered(emptyList<String>(), { it }) { it }
        assertEquals(emptyList<LetterRow<String>>(), list.rows)
        assertEquals(emptySet<String>(), list.letters)
    }
}
