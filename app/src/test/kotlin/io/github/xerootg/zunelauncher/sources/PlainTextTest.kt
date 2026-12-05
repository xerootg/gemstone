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
    fun notesLoseTheirTagsAndKeepABlankLineBetweenParagraphs() {
        assertEquals("one & two\n\nthree", plainText("<p>one &amp; <i>two</i></p>\n\n<p>three</p>"))
        assertEquals("a\nb", plainText("a<br/>b"))
        assertEquals("it’s “quoted” …", plainText("it&rsquo;s &#8220;quoted&#x201D; &hellip;"))
        // An entity this app does not know stays as it was rather than vanish.
        assertEquals("&unknown;", plainText("&unknown;"))
        assertEquals("", plainText("   "))
    }

    @Test
    fun notesPutListItemsAndBlocksOnLinesOfTheirOwn() {
        assertEquals("one\ntwo\nthree", plainText("<ul><li>one</li><li>two</li></ul><div>three</div>"))
        assertEquals("a < b", plainText("a < b"))
    }

    @Test
    fun namesHaveTheirEntitiesDecodedAndNothingElseTouched() {
        assertEquals("Rock & Roll <b>", withEntities("Rock &amp; Roll &lt;b&gt;"))
        assertEquals("Café  &bogus;", withEntities("Caf&eacute;  &bogus;"))
    }

    @Test
    fun spansWithoutTheirEndStayAndLaterOnesStillGo() {
        assertEquals("a b", plainText("<style>p{}</style>a<script>x()</script> b"))
        // A script never closed leaves its words; a closed style after it still goes.
        assertEquals("a x() b", plainText("a <script>x() <style>p{}</style>b"))
        assertEquals("one two read more", plainText("one <a href='x'>Read more</a>two <a href='y'>read more"))
    }

    // Openers with no closers, hundreds of thousands of characters of them, as a hostile feed
    // could send: cleaning must stay linear in the length, not rescan to the end for each.
    @Test(timeout = 2_000)
    fun manyOpenLinksCleanQuickly() {
        plainText("<a ".repeat(100_000))
    }

    @Test(timeout = 2_000)
    fun manyOpenScriptsCleanQuickly() {
        plainText("<script>".repeat(40_000))
        plainText("<style x".repeat(40_000))
    }

    @Test(timeout = 2_000)
    fun manyOpenReadMoreLinksCleanQuickly() {
        plainText("<a>read more ".repeat(25_000))
    }

    @Test(timeout = 2_000)
    fun manyOpenLinkTagsCleanQuickly() {
        plainText("<link ".repeat(50_000))
        plainText("<p".repeat(150_000))
    }
}
