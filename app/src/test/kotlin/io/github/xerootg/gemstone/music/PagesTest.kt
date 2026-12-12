package io.github.xerootg.gemstone.music

import io.github.xerootg.gemstone.media.LocalLibrary
import io.github.xerootg.gemstone.media.MediaId
import io.github.xerootg.gemstone.media.Video
import io.github.xerootg.gemstone.ui.IndexLetters
import io.github.xerootg.gemstone.ui.Landing
import io.github.xerootg.gemstone.ui.LetterRow
import io.github.xerootg.gemstone.ui.landing
import io.github.xerootg.gemstone.ui.Seek
import io.github.xerootg.gemstone.ui.seekUntilSettled
import io.github.xerootg.gemstone.ui.groupLetter
import io.github.xerootg.gemstone.ui.lettered
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun aListSortedWithoutArticlesIsFiledAndSoughtTheSameWay() = runBlocking {
        // A server's order: by sort name, which drops a leading "the", so "The a003" is among the A's.
        val films = names.mapIndexed { i, sort -> Video(MediaId("s", MediaId.Kind.Video, "$i"), if (i % 3 == 0) "The $sort" else sort, 0, null, "", sortName = sort) }
        val pages = Pages(this) { from, count -> LocalLibrary.pageOf(films, from, count) }
        pages.restart()
        pages.upTo(0)
        val first = pages.items!!
        assertTrue(first.any { it.title.startsWith("The ") })
        // Filed by sort name the first page is all A's: later pages land below it, and the far
        // letter is still to be read.
        assertEquals(setOf("A"), lettered(first, Video::sortName) { it.id.encoded }.letters)
        assertFalse(Pages.filedUnder(first, 0, "M") { groupLetter(it.sortName) })

        assertEquals(Seek.Found, pages.seek("M") { groupLetter(it.sortName) })
        assertTrue(pages.items!!.any { groupLetter(it.sortName) == "M" })
    }

    @Test
    fun seekToALetterWithNothingEndsAtTheList() = runBlocking {
        val pages = Pages(this) { from, count -> LocalLibrary.pageOf(names.filter { !it.startsWith("z") }, from, count) }
        pages.restart()
        assertEquals(Seek.Absent, pages.seek("Z") { groupLetter(it) })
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
    fun seekFindsAnAccentedTitleThatSortsAfterTheLastLetter() = runBlocking {
        // No plain E names: the only E title is accented, so a plain sort puts it after Z, many
        // pages past the first; F to Z are read long before it.
        val library = names.filter { !it.startsWith("e") } + "émile"
        val pages = Pages(this) { from, count -> LocalLibrary.pageOf(library, from, count) }
        pages.restart()
        pages.upTo(0)
        assertFalse(pages.items!!.contains("émile"))

        assertEquals(Seek.Found, pages.seek("E") { groupLetter(it) })
        val list = lettered(pages.items!!, { it }, pages.done) { it }
        assertTrue("E" in list.letters)
        // The touch lands on E, where the list files the accented title, not on the next letter.
        assertEquals(Landing("E"), landing("E", list, Seek.Found))
        assertEquals("émile", list.rows[list.rowOf("E") + 1].let { (it as LetterRow.Item).item })
    }

    // Far longer than one seek reads: 2000 names under each of A to Y.
    private val long = IndexLetters.drop(1).dropLast(1).flatMap { letter -> (1..2000).map { "$letter%04d".format(it).lowercase() } }

    @Test
    fun aSeekCutShortByItsBudgetIsNotTakenForALetterWithNothing() = runBlocking {
        val pages = Pages(this) { from, count -> LocalLibrary.pageOf(long, from, count) }
        pages.restart()
        pages.upTo(0)

        // Y is there, but past what one seek reads: not found yet, and not absent either.
        assertEquals(Seek.NotYet, pages.seek("Y") { groupLetter(it) })
        assertFalse(pages.done)
        val first = pages.items!!.size
        assertTrue(first in Pages.SEEK_BUDGET..Pages.SEEK_BUDGET + Pages.PAGE + Pages.LONGEST)
        assertTrue(pages.items!!.none { groupLetter(it) == "Y" })
        // So the touch keeps waiting instead of landing on the last letter read.
        val list = lettered(pages.items!!, { it }, pages.done) { it }
        assertNull(landing("Y", list, null))

        // The next seek takes up where this one stopped.
        assertEquals(Seek.Found, pages.seek("Y") { groupLetter(it) })
        assertTrue(pages.items!!.size > first)
    }

    @Test
    fun oneTouchOnALetterBeyondTheBudgetLandsOnIt() = runBlocking {
        val pages = Pages(this) { from, count -> LocalLibrary.pageOf(long, from, count) }
        pages.restart()
        pages.upTo(0)

        val result = seekUntilSettled("Y") { letter -> pages.seek(letter) { groupLetter(it) } }
        assertEquals(Seek.Found, result)
        val list = lettered(pages.items!!, { it }, pages.done) { it }
        assertEquals(Landing("Y"), landing("Y", list, result))
    }

    @Test
    fun oneTouchOnALetterWithNothingReadsToTheEndBeforeLandingElsewhere() = runBlocking {
        val pages = Pages(this) { from, count -> LocalLibrary.pageOf(long, from, count) }
        pages.restart()
        pages.upTo(0)

        val result = seekUntilSettled("Z") { letter -> pages.seek(letter) { groupLetter(it) } }
        assertEquals(Seek.Absent, result)
        assertTrue(pages.done)
        assertEquals(long, pages.items)
        val list = lettered(pages.items!!, { it }, pages.done) { it }
        assertEquals(Landing("Y"), landing("Z", list, result))
    }

    @Test
    fun aSeekDroppedByARestartIsNotTakenForALetterWithNothing() = runBlocking {
        val pages = Pages(this, ::fetch)
        pages.restart()
        pages.upTo(0)

        val seek = async { pages.seek("S") { groupLetter(it) } }
        yield()
        // The source changed while the seek was waiting to read: the restart drops it.
        pages.restart()
        assertEquals(Seek.NotYet, seek.await())
        // Asked again, it reads on from the fresh list and finds it.
        assertEquals(Seek.Found, pages.seek("S") { groupLetter(it) })
    }

    @Test
    fun filedUnderLooksOnlyFromWhereItIsAsked() {
        assertTrue(Pages.filedUnder(listOf("apple", "banana"), 0, "B") { groupLetter(it) })
        assertFalse(Pages.filedUnder(listOf("banana", "cherry"), 1, "B") { groupLetter(it) })
        // A later letter says nothing about this one: a name of it may still sort further on.
        assertFalse(Pages.filedUnder(listOf("apple", "cherry"), 0, "B") { groupLetter(it) })
        assertTrue(Pages.filedUnder(listOf("émile"), 0, "E") { groupLetter(it) })
    }
}
