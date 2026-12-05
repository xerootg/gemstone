package io.github.xerootg.zunelauncher.sources.feeds

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedParserTest {
    private fun parse(text: String) = FeedCanned.parser().parse(text.toByteArray())

    @Test
    fun rssShowAndEpisodesNewestFirst() {
        val feed = parse(FeedCanned.rss)
        assertEquals("Night Shift", feed.title)
        assertEquals("Ann Host", feed.author)
        // The podcast picture wins over the plain RSS one.
        assertEquals("https://example.com/show.jpg", feed.image)
        // The item with only a picture is not an episode.
        assertEquals(listOf("Newer one", "Older one"), feed.episodes.map { it.title })
        val newer = feed.episodes[0]
        assertEquals("https://cdn.example.com/2.mp3?token=secret", newer.url)
        assertEquals("ep-2", newer.guid)
        assertEquals(125_000L, newer.durationMs)
        assertEquals("https://example.com/ep2.jpg", newer.image)
        // The full notes are chosen over the short description, and read as plain text.
        assertEquals("Full notes\n\nsecond", newer.description)
        val older = feed.episodes[1]
        assertEquals(3_723_000L, older.durationMs)
        assertEquals("Plain & simple", older.description)
        assertNull(older.image)
    }

    @Test
    fun atomFeedsToo() {
        val feed = parse(FeedCanned.atom)
        assertEquals("Atom Cast", feed.title)
        assertEquals("Bea Writer", feed.author)
        assertEquals("https://example.com/logo.png", feed.image)
        val first = feed.episodes.single()
        assertEquals("https://example.com/1.ogg", first.url)
        assertEquals("urn:1", first.guid)
        assertTrue(first.publishedMs > 0)
        assertEquals("One\n\nTwo cooperate\nThree", first.description)
    }

    @Test
    fun theMessRealFeedsContainIsTolerated() {
        val feed = parse(FeedCanned.messy)
        assertEquals("Messy & Co", feed.title)
        // The repeat is kept once, the item with no file is passed over, and Media RSS counts.
        assertEquals(listOf("http://example.com/a.mp3", "http://example.com/b.m4a"), feed.episodes.map { it.url })
        assertEquals("A one", feed.episodes[0].title)
    }

    @Test
    fun documentTypeDeclarationsAreRefusedSoNoEntityIsExpanded() {
        assertThrows(NotAFeed::class.java) { parse(FeedCanned.laughs) }
        assertThrows(NotAFeed::class.java) { parse(FeedCanned.external) }
    }

    @Test
    fun aBrokenCharacterReferenceIsNotAFeedRatherThanACrash() {
        for (broken in listOf("&#amp;", "&;")) {
            val text = "<rss><channel><title>t</title><item><title>a $broken b</title><enclosure url=\"https://x.org/1.mp3\"/></item></channel></rss>"
            // Either read past or refused; never a runtime error out of the parser.
            try {
                parse(text)
            } catch (e: NotAFeed) {
                // refused, as a broken feed
            }
        }
    }

    @Test
    fun aWebPageOrNothingIsNotAFeed() {
        assertThrows(NotAFeed::class.java) { parse(FeedCanned.html) }
        assertThrows(NotAFeed::class.java) { parse("") }
    }

    @Test
    fun aFeedCutShortGivesWhatWasRead() {
        val feed = parse("<rss><channel><title>cut off</title><item><title>whole</title><enclosure url=\"https://x.org/1.mp3\"/></item><item><title>ha")
        assertEquals("cut off", feed.title)
        assertEquals(listOf("whole"), feed.episodes.map { it.title })
    }

    @Test
    fun endlesslyNestedTagsAreRefusedBeforeTheyFillTheMemory() {
        assertThrows(NotAFeed::class.java) { parse("<rss>" + "<a>".repeat(5_000)) }
    }

    @Test
    fun onlyTheNewestEpisodesAreKept() {
        val items = (1..600).joinToString("") { "<item><title>e$it</title><pubDate>${it % 28 + 1} Jan 2020</pubDate><enclosure url=\"https://x.org/$it.mp3\"/></item>" }
        assertEquals(500, parse("<rss><channel><title>long</title>$items</channel></rss>").episodes.size)
    }

    @Test
    fun notesNestedToCopyTheirTextOverAndOverAreRefusedBeforeTheyFillTheMemory() {
        val depth = 60
        val words = "x".repeat(FeedParser.MAX_TEXT / depth + 1)
        val notes = "<div>".repeat(depth) + words + "</div>".repeat(depth)
        assertThrows(NotAFeed::class.java) {
            parse("<feed><entry><content type=\"xhtml\">$notes</content><link rel=\"enclosure\" href=\"https://x.org/1.mp3\"/></entry></feed>")
        }
    }

    @Test
    fun countlessItemsAreHeldToTheNewestWhileReading() {
        val items = (1..3_000).joinToString("") {
            "<item><title>e$it</title><pubDate>${java.time.Instant.ofEpochSecond(it * 3_600L)}</pubDate><enclosure url=\"https://x.org/$it.mp3\"/></item>"
        }
        val episodes = parse("<rss><channel><title>long</title>$items</channel></rss>").episodes
        assertEquals(500, episodes.size)
        assertEquals("e3000", episodes.first().title)
        assertEquals("e2501", episodes.last().title)
    }

    @Test(timeout = 5_000)
    fun longNotesAreCutBeforeTheyAreCleanedAndAnyHalfTagWithThem() {
        // The words end just short of the cut, so the link after them is cut in two.
        val notes = "word ".repeat(FeedParser.MAX_NOTES / 5) + "<a href=\"https://x.org/\">more</a>" + "<a ".repeat(500_000)
        val text = notes.replace("&", "&amp;").replace("<", "&lt;")
        val description = parse("<rss><channel><title>t</title><item><description>$text</description><enclosure url=\"https://x.org/1.mp3\"/></item></channel></rss>")
            .episodes.single().description
        assertTrue(description.length < FeedParser.MAX_NOTES)
        assertTrue(description.endsWith("word"))
    }

    @Test(timeout = 2_000)
    fun aPageOfOpenLinkTagsIsSearchedQuickly() {
        val page = ("<link ".repeat(50_000)).toByteArray()
        assertNull(FeedFetcher.feedLinkIn(page, "https://x.org/".toHttpUrl()))
    }

    @Test
    fun aPageNamesItsFeed() {
        val page = """<html><head><link rel="alternate" type="application/rss+xml" href="/feed.xml"></head></html>""".toByteArray()
        assertEquals("https://x.org/feed.xml", FeedFetcher.feedLinkIn(page, "https://x.org/show".toHttpUrl()).toString())
    }
}
