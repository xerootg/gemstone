package io.github.xerootg.zunelauncher.sources.audiobookshelf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AbsMappingTest {
    @Test
    fun notesLoseTheirTagsAndKeepTheirParagraphs() {
        assertEquals("one & two\nthree", AbsMapping.plainText("<p>one &amp; <i>two</i></p>\n\n<p>three</p>"))
        assertEquals("a\nb", AbsMapping.plainText("a<br/>b"))
        assertEquals("it’s “quoted” …", AbsMapping.plainText("it&rsquo;s &#8220;quoted&#x201D; &hellip;"))
        // An entity this app does not know stays as it was rather than vanish.
        assertEquals("&unknown;", AbsMapping.plainText("&unknown;"))
        assertEquals("", AbsMapping.plainText("   "))
    }

    @Test
    fun secondsBecomeMillisecondsAndNonsenseBecomesZero() {
        assertEquals(1_500L, AbsMapping.msOf(1.5))
        assertEquals(0L, AbsMapping.msOf(null))
        assertEquals(0L, AbsMapping.msOf(-3.0))
        assertEquals(0L, AbsMapping.msOf(Double.NaN))
    }

    @Test
    fun placesAreFiledByItemAndEpisode() {
        assertEquals("li-1", AbsMapping.placeKey(Progress("li-1")))
        assertEquals("li-1/ep-2", AbsMapping.placeKey(Progress("li-1", "ep-2")))
        assertEquals(0L, AbsMapping.resumeOf(Progress("li-1", currentTime = 50.0, isFinished = true)))
        assertEquals(50_000L, AbsMapping.resumeOf(Progress("li-1", currentTime = 50.0)))
    }

    @Test
    fun sortNamesFollowTheServersSetting() {
        val meta = Metadata(title = "The Hobbit", titleIgnorePrefix = "Hobbit, The")
        assertEquals("Hobbit, The", AbsMapping.sortNameOf(meta, "The Hobbit", ignorePrefix = true))
        assertEquals("The Hobbit", AbsMapping.sortNameOf(meta, "The Hobbit", ignorePrefix = false))
        assertEquals("Emma", AbsMapping.sortNameOf(Metadata(title = "Emma"), "Emma", ignorePrefix = true))
    }

    @Test
    fun tokenExpiryIsReadFromTheTokenItself() {
        assertEquals(2_000_000L, AbsTokens.expiresAt(AbsCanned.jwt(2_000)))
        assertNull(AbsTokens.expiresAt("not-a-token"))
        assertNull(AbsTokens.expiresAt("a.b.c"))
        assertTrue(AbsTokens.expiresSoon(AbsCanned.jwt(2_000), now = 1_950_000L))
        assertFalse(AbsTokens.expiresSoon(AbsCanned.jwt(2_000), now = 1_000_000L))
        // A token with no expiry, or an API key, is never renewed.
        assertFalse(AbsTokens.expiresSoon("key-9", now = Long.MAX_VALUE))
    }

    @Test
    fun listeningIsCountedOnlyWhilePlayingAndAtMostAMinute() {
        assertEquals(10.0, AudiobookshelfSource.listenedSeconds(true, 0, 10_000), 0.0)
        assertEquals(0.0, AudiobookshelfSource.listenedSeconds(false, 0, 10_000), 0.0)
        assertEquals(AudiobookshelfSource.MOST_HEARD_S, AudiobookshelfSource.listenedSeconds(true, 0, 3_600_000), 0.0)
        assertEquals(0.0, AudiobookshelfSource.listenedSeconds(true, 10_000, 0), 0.0)
    }

    @Test
    fun episodeKeysSplitIntoPodcastAndEpisode() {
        assertEquals("li-1" to "ep-2", AudiobookshelfSource.episodeKey("li-1/ep-2"))
        assertNull(AudiobookshelfSource.episodeKey("li-1"))
        assertNull(AudiobookshelfSource.episodeKey("/ep"))
        assertNull(AudiobookshelfSource.episodeKey("li/"))
    }
}
