package io.github.xerootg.zunelauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinksTest {
    private fun words(text: String) = NotePiece.Words(text)
    private fun link(text: String, target: String = text) = NotePiece.Link(text, target)

    @Test
    fun plainTextIsOneRunOfWords() {
        assertEquals(listOf(words("nothing to open here")), splitLinks("nothing to open here"))
    }

    @Test
    fun anAddressSplitsTheWordsAroundIt() {
        assertEquals(
            listOf(words("Support us at "), link("https://example.org/give"), words(" today")),
            splitLinks("Support us at https://example.org/give today"),
        )
    }

    @Test
    fun aSentencesPunctuationIsNotPartOfTheAddress() {
        assertEquals(
            listOf(words("See "), link("https://example.org/a"), words(".")),
            splitLinks("See https://example.org/a."),
        )
        assertEquals(
            listOf(words("("), link("https://example.org/x"), words("), then")),
            splitLinks("(https://example.org/x), then"),
        )
    }

    @Test
    fun aClosingQuoteIsNotPartOfTheAddress() {
        assertEquals(
            listOf(words("\u201C"), link("https://example.org/episode"), words("\u201D")),
            splitLinks("\u201Chttps://example.org/episode\u201D"),
        )
    }

    @Test
    fun aBracketTheAddressOpensStaysWithIt() {
        val wiki = "https://en.wikipedia.org/wiki/Air_(band)"
        assertEquals(listOf(link(wiki)), splitLinks(wiki))
    }

    @Test
    fun closingBracketsItDidNotOpenComeOffInOrder() {
        val pieces = splitLinks("(see (https://example.org/Air_(band)))." + ")".repeat(2000))
        assertEquals(link("https://example.org/Air_(band)"), pieces[1])
    }

    @Test
    fun anAddressWithoutItsSchemeOpensOverHttps() {
        assertEquals(listOf(link("www.example.org/show", "https://www.example.org/show")), splitLinks("www.example.org/show"))
    }

    @Test
    fun onlyWebAddressesAreFound() {
        val pieces = splitLinks("mail me@example.org or call tel:123 or javascript:alert(1)")
        assertTrue(pieces.all { it is NotePiece.Words })
    }

    @Test
    fun paragraphsAndLinesAreKept() {
        val text = "One.\n\nhttps://example.org\nTwo."
        assertEquals(listOf(words("One.\n\n"), link("https://example.org"), words("\nTwo.")), splitLinks(text))
    }

    @Test
    fun aLongAddressBreaksAfterItsSlashesAndBeforeItsQuery() {
        val shown = breakable("https://podcasts.example.com/us/podcast/better-offline/id1730587238?i=1000&l=en")
        assertEquals(
            "https://podcasts.example.com/\u200Bus/\u200Bpodcast/\u200Bbetter-offline/\u200Bid1730587238\u200B?i=1000\u200B&l=en",
            shown,
        )
    }

    @Test
    fun theSchemesSlashesAndAFinalSlashAddNoBreak() {
        assertEquals("https://example.org/", breakable("https://example.org/"))
        assertEquals("www.example.org/\u200Ba", breakable("www.example.org/a"))
    }
}
