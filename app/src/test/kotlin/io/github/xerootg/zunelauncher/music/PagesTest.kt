package io.github.xerootg.zunelauncher.music

import io.github.xerootg.zunelauncher.media.LocalLibrary
import io.github.xerootg.zunelauncher.ui.IndexLetters
import io.github.xerootg.zunelauncher.ui.groupLetter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PagesTest {
    // 300 names under each letter, in name order: far more than one page.
    private val names = IndexLetters.drop(1).flatMap { letter -> (1..300).map { "$letter%03d".format(it).lowercase() } }

    private fun fetch(from: Int, count: Int) = LocalLibrary.pageOf(names, from, count)

    @Test
    fun seekReadsOnToAFarLetterAndNoFurtherThanNeeded() = runBlocking {
        val pages = Pages(this, ::fetch)
        pages.restart()
        pages.upTo(0)
        assertEquals(Pages.PAGE, pages.items!!.size)

        pages.seek("S") { groupLetter(it) }
        pages.upTo(0)
        val read = pages.items!!
        assertTrue(read.any { groupLetter(it) == "S" })
        assertFalse(pages.done)
        assertTrue(read.size < names.size)
    }

    @Test
    fun seekToALetterWithNothingEndsAtTheList() = runBlocking {
        val pages = Pages(this) { from, count -> LocalLibrary.pageOf(names.filter { !it.startsWith("z") }, from, count) }
        pages.restart()
        pages.seek("Z") { groupLetter(it) }
        pages.upTo(0)
        assertTrue(pages.done)
    }

    @Test
    fun restartKeepsHowFarItHadRead() = runBlocking {
        val pages = Pages(this, ::fetch)
        pages.restart()
        assertEquals(1000, pages.upTo(1000).size)
        pages.restart()
        pages.upTo(0)
        assertEquals(1000, pages.items!!.size)
        assertEquals(names.take(1000), pages.items)
    }

    @Test
    fun moreDuringARestartIsReadAfterIt() = runBlocking {
        val pages = Pages(this, ::fetch)
        pages.restart()
        pages.upTo(0)
        pages.restart()
        // Asked twice while the restart reads: one page more, once it has landed.
        pages.more()
        pages.more()
        pages.upTo(0)
        assertEquals(2 * Pages.PAGE, pages.items!!.size)
        assertEquals(names.take(2 * Pages.PAGE), pages.items)
    }

    @Test
    fun upToReadsTheWholeListWhenShorter() = runBlocking {
        val pages = Pages(this, ::fetch)
        pages.restart()
        assertEquals(names, pages.upTo(names.size + 1))
        assertTrue(pages.done)
    }

    @Test
    fun reachedLooksForTheLetterOrOneAfterIt() {
        assertTrue(Pages.reached(listOf("apple", "cherry"), "B") { groupLetter(it) })
        assertFalse(Pages.reached(listOf("apple", "banana"), "C") { groupLetter(it) })
        // Names filed under '#' say nothing about how far the letters have got.
        assertFalse(Pages.reached(listOf("1999", "apple"), "B") { groupLetter(it) })
        assertTrue(Pages.reached(listOf("apple"), "#") { groupLetter(it) })
    }
}
