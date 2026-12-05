package io.github.xerootg.zunelauncher.podcasts

import io.github.xerootg.zunelauncher.media.Book
import io.github.xerootg.zunelauncher.media.Chapter
import io.github.xerootg.zunelauncher.media.Episode
import io.github.xerootg.zunelauncher.media.MediaId
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneOffset
import java.util.Locale

class SpokenLogicTest {
    private fun episode(key: String, finished: Boolean = false, resumeMs: Long = 0) =
        Episode(MediaId("abs", MediaId.Kind.Episode, key), key, "show", 1339761600000, 1_454_000, null, "", resumeMs = resumeMs, finished = finished)

    @Test
    fun placeLinesSayHowFarOrHowLong() {
        assertEquals("finished", placeLine(40_000, 100_000, finished = true))
        assertEquals("2:30:00 of 10:00:00", placeLine(9_000_000, 36_000_000, finished = false))
        assertEquals("from 0:40", placeLine(40_000, 0, finished = false))
        assertEquals("24:14", placeLine(0, 1_454_000, finished = false))
        assertEquals("", placeLine(0, 0, finished = false))
    }

    @Test
    fun rowLinesJoinWhatIsKnown() {
        val book = Book(MediaId("abs", MediaId.Kind.Book, "b"), "Dune", "Frank Herbert", "", 36_000_000, null, "", resumeMs = 9_000_000)
        assertEquals("Frank Herbert · 2:30:00 of 10:00:00", bookLine(book))
        assertEquals("15 june 2012 · 24:14", episodeLine(episode("e"), ZoneOffset.UTC, Locale.ENGLISH))
        assertEquals("", dateLine(0))
    }

    @Test
    fun aPodcastPlaysItsUnheardEpisodesNewestFirst() {
        fun keys(list: List<Episode>) = list.map { it.id.key }
        // Heard ones are passed over further down the list too, not played again on the way.
        assertEquals(listOf("4", "2"), keys(unheard(listOf(episode("5", finished = true), episode("4"), episode("3", finished = true), episode("2")))))
        assertEquals(listOf("2"), keys(unheard(listOf(episode("2", finished = true), episode("1", finished = true)))))
        assertEquals(emptyList<String>(), keys(unheard(emptyList())))
        assertEquals(12L, resumeOf(episode("x", resumeMs = 12)))
    }

    @Test
    fun theChapterPlayingIsTheLastToHaveBegun() {
        val chapters = listOf(Chapter("one", 0, 100), Chapter("two", 100, 200), Chapter("three", 200, 300))
        assertEquals(0, chapterAt(chapters, 0))
        assertEquals(1, chapterAt(chapters, 150))
        assertEquals(2, chapterAt(chapters, 900))
        assertEquals(-1, chapterAt(emptyList(), 50))
        // Before a first chapter that does not start at zero, the first still counts.
        assertEquals(0, chapterAt(listOf(Chapter("late", 10_000, 20_000)), 0))
        assertEquals("chapter 2 of 3", chapterLine(1, 3))
        assertEquals("", chapterLine(-1, 0))
        assertEquals("from 0:00 · 1:40", chapterDetail(Chapter("one", 0, 100_000)))
    }
}
