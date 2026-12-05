package io.github.xerootg.zunelauncher.sources

import org.junit.Assert.assertEquals
import org.junit.Test

class PlainTextTest {
    @Test
    fun notesLoseTheirTagsAndKeepTheirParagraphs() {
        assertEquals("one & two\nthree", plainText("<p>one &amp; <i>two</i></p>\n\n<p>three</p>"))
        assertEquals("a\nb", plainText("a<br/>b"))
        assertEquals("it’s “quoted” …", plainText("it&rsquo;s &#8220;quoted&#x201D; &hellip;"))
        // An entity this app does not know stays as it was rather than vanish.
        assertEquals("&unknown;", plainText("&unknown;"))
        assertEquals("", plainText("   "))
    }
}
