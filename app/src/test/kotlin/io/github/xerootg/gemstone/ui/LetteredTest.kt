package io.github.xerootg.gemstone.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LetteredTest {
    @Test
    fun aTouchWaitsForItsSeekAndLandsOnTheNearestOnlyWhenNothingIsComing() {
        // Read so far: A and F. An accented E title may still be on its way, sorted after Z.
        val read = lettered(listOf("abba", "fame"), { it }, complete = false) { it }
        // While the seek reads, the touch waits, though F (after E) is already in.
        assertNull(landing("E", read, null))
        // The seek found E but the list has yet to show it: still waiting.
        assertNull(landing("E", read, Seek.Found))
        // Once it is in, its own letter.
        val arrived = lettered(listOf("abba", "fame", "émile"), { it }, complete = false) { it }
        assertEquals(Landing("E"), landing("E", arrived, Seek.Found))
        // A seek that stopped short has not settled it: still waiting.
        assertNull(landing("E", read, Seek.NotYet))
        // The seek read to the end without it: the nearest letter that has something.
        assertEquals(Landing("F"), landing("E", read, Seek.Absent))
        // A complete list never waits.
        val whole = lettered(listOf("abba", "fame"), { it }) { it }
        assertEquals(Landing("F"), landing("E", whole, null))
        assertEquals(Landing(null), landing("E", lettered(emptyList<String>(), { it }) { it }, null))
    }

    @Test
    fun aTouchSeeksAgainUntilTheLetterIsSettled() = kotlinx.coroutines.runBlocking {
        val answers = ArrayDeque(listOf(Seek.NotYet, Seek.NotYet, Seek.Found))
        var asked = 0
        assertEquals(Seek.Found, seekUntilSettled("Q") { asked++; answers.removeFirst() })
        assertEquals(3, asked)
        assertEquals(Seek.Absent, seekUntilSettled("Q") { Seek.Absent })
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

    @Test
    fun aListStillOnItsWayLoadsAndOnlyOneFoundEmptySaysSo() {
        val none = Lettered<String>(emptyList(), complete = true)
        val more = Lettered<String>(emptyList(), complete = false)
        val some = lettered(listOf("abba"), { it }, complete = false) { it }
        // Not read yet, or nothing yet with more to come: still loading, and nothing said.
        assertEquals(true, stillComing(null))
        assertEquals(true, stillComing(more))
        assertEquals(null, emptyLine(more, "nothing"))
        assertEquals(null, emptyLine(null, "nothing"))
        // Rows already there show, even with more to come.
        assertEquals(false, stillComing(some))
        assertEquals(null, emptyLine(some, "nothing"))
        // Read to its end and empty: the line.
        assertEquals(false, stillComing(none))
        assertEquals("nothing", emptyLine(none, "nothing"))
    }
}
