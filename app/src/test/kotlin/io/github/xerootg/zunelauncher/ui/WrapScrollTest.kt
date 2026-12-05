package io.github.xerootg.zunelauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WrapScrollTest {
    // The ends a layout gives for each line, as offsets into the text.
    private fun ends(text: String, vararg lines: String): List<Int> {
        var at = 0
        return lines.map { line ->
            at = text.indexOf(line, at) + line.length
            at
        }
    }

    @Test
    fun aNameThatFitsOneLineStaysOneLine() {
        val shown = wrapThenScroll("Air", listOf(3), maxLines = 2)
        assertEquals(listOf("Air"), shown.lines)
        assertFalse(shown.scrolls)
    }

    @Test
    fun aLongerNameTakesASecondLineAndDoesNotScroll() {
        val text = "Godspeed You! Black Emperor"
        val shown = wrapThenScroll(text, ends(text, "Godspeed You! ", "Black Emperor"), maxLines = 2)
        assertEquals(listOf("Godspeed You!", "Black Emperor"), shown.lines)
        assertFalse(shown.scrolls)
    }

    @Test
    fun whatStillDoesNotFitStaysOnTheLastLineWhichScrolls() {
        val text = "The Ice Cream Man Is Coming Down The Street"
        val shown = wrapThenScroll(text, ends(text, "The Ice Cream ", "Man Is Coming ", "Down The Street"), maxLines = 2)
        assertEquals(listOf("The Ice Cream", "Man Is Coming Down The Street"), shown.lines)
        assertTrue(shown.scrolls)
    }

    @Test
    fun oneLineAllowedHoldsTheWholeTextAndScrolls() {
        val text = "one two three"
        val shown = wrapThenScroll(text, ends(text, "one two ", "three"), maxLines = 1)
        assertEquals(listOf("one two three"), shown.lines)
        assertTrue(shown.scrolls)
    }

    @Test
    fun nothingIsEverEndedWithAnEllipsis() {
        val text = "a b c d e f"
        val shown = wrapThenScroll(text, ends(text, "a b ", "c d ", "e f"), maxLines = 2)
        assertEquals(text, shown.lines.joinToString(" "))
        assertFalse(shown.lines.any { it.contains('…') })
    }

    @Test
    fun hardLineBreaksInTheScrollingRestBecomeSpaces() {
        val text = "One\nTwo\nThree"
        val shown = wrapThenScroll(text, ends(text, "One\n", "Two\n", "Three"), maxLines = 2)
        assertEquals(listOf("One", "Two Three"), shown.lines)
        assertTrue(shown.scrolls)
    }

    @Test
    fun anEmptyNameIsOneEmptyLine() {
        assertEquals(WrapLines(listOf(""), scrolls = false), wrapThenScroll("", listOf(0), maxLines = 2))
    }
}
