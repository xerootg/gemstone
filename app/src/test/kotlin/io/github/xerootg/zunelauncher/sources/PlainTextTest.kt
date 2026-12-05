package io.github.xerootg.zunelauncher.sources

import org.junit.Assert.assertEquals
import org.junit.Test

class PlainTextTest {
    @Test
    fun tagsGoAndTheirWordsStay() {
        assertEquals("Air are a French duo.", plainText("<b>Air</b> are a <i>French</i> duo."))
    }

    @Test
    fun theReadMoreLinkGoesWithItsWords() {
        val bio = """Air are a duo from Versailles. <a target='_blank' href="https://example.org/music/Air">Read more on the web</a> Text is available under a free licence."""
        assertEquals("Air are a duo from Versailles. Text is available under a free licence.", plainText(bio))
    }

    @Test
    fun accentedLettersAndSignsAreDecoded() {
        assertEquals("Beyoncé, Björk, Émilie © ½", plainText("Beyonc&eacute;, Bj&ouml;rk, &Eacute;milie &copy; &frac12;"))
        assertEquals("&Bogus; stays", plainText("&Bogus; stays"))
    }

    @Test
    fun aBareLessThanIsText() {
        assertEquals("a < b and c > d", plainText("a < b and c > d"))
    }

    @Test
    fun otherLinksKeepTheirWords() {
        assertEquals("Formed with Nicolas Godin.", plainText("""Formed with <a href="x">Nicolas Godin</a>."""))
    }

    @Test
    fun breaksAndParagraphsBecomeNewlines() {
        assertEquals("One.\nTwo.\n\nThree.", plainText("<p>One.<br/>Two.</p>\n\n\n<p>Three.</p>"))
    }

    @Test
    fun entitiesAreDecodedOnce() {
        assertEquals("Rock & roll <live> \"quoted\" café ’ &lt;", plainText("Rock &amp; roll &lt;live&gt; &quot;quoted&quot; caf&#233; &#x2019; &amp;lt;"))
    }

    @Test
    fun unknownEntitiesAndBadCodesAreLeftOrDropped() {
        assertEquals("a &bogus; b c", plainText("a &bogus; b &#0;c"))
    }

    @Test
    fun scriptsAndRunsOfSpaceGo() {
        assertEquals("a b", plainText("a<script>alert(1)</script>   \t b&nbsp;&nbsp;"))
    }

    @Test
    fun emptyStaysEmpty() {
        assertEquals("", plainText("  <p></p>  "))
    }

    @Test
    fun notesLoseTheirTagsAndKeepTheirParagraphs() {
        assertEquals("one & two\nthree", plainNotes("<p>one &amp; <i>two</i></p>\n\n<p>three</p>"))
        assertEquals("a\nb", plainNotes("a<br/>b"))
        assertEquals("it’s “quoted” …", plainNotes("it&rsquo;s &#8220;quoted&#x201D; &hellip;"))
        // An entity this app does not know stays as it was rather than vanish.
        assertEquals("&unknown;", plainNotes("&unknown;"))
        assertEquals("", plainNotes("   "))
    }

    @Test
    fun notesPutListItemsAndBlocksOnLinesOfTheirOwn() {
        assertEquals("one\ntwo\nthree", plainNotes("<ul><li>one</li><li>two</li></ul><div>three</div>"))
        assertEquals("a < b", plainNotes("a < b"))
    }

    @Test
    fun namesHaveTheirEntitiesDecodedAndNothingElseTouched() {
        assertEquals("Rock & Roll <b>", withEntities("Rock &amp; Roll &lt;b&gt;"))
        assertEquals("Café  &bogus;", withEntities("Caf&eacute;  &bogus;"))
    }
}
