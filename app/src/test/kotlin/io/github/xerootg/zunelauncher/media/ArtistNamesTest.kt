package io.github.xerootg.zunelauncher.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistNamesTest {
    private fun pick(wanted: String, vararg found: String) = ArtistNames.pick(wanted, found.toList()) { it }

    @Test
    fun theSameNameInAnotherCaseAgrees() {
        assertEquals("AIR", pick("Air", "Air Supply", "AIR"))
    }

    @Test
    fun aLeadingTheDoesNotCount() {
        assertEquals("Beatles", pick("The Beatles", "Beatles"))
        assertEquals("The Beatles", pick("beatles", "The Beatles"))
        // A band called just "The" keeps its name, and "Theatre" is not "atre".
        assertTrue(ArtistNames.same("The The", "the the"))
        assertFalse(ArtistNames.same("Theatre", "atre"))
    }

    @Test
    fun spacingAndPunctuationDoNotCount() {
        assertTrue(ArtistNames.same("Guns N' Roses", "guns n roses"))
        assertTrue(ArtistNames.same("  AC/DC ", "ACDC"))
        assertTrue(ArtistNames.same("Sigur  Rós", "sigur rós"))
    }

    @Test
    fun accentsDoNotCountHoweverTheyAreWritten() {
        assertTrue(ArtistNames.same("Sigur Rós", "Sigur Ros"))
        // A composed ó against o followed by a combining accent.
        assertTrue(ArtistNames.same("Sigur R\u00f3s", "Sigur Ro\u0301s"))
        assertTrue(ArtistNames.same("Björk", "bjork"))
    }

    @Test
    fun aNearMissIsRefused() {
        assertNull(pick("10 Years", "Ten Years", "10 Years After"))
        assertNull(pick("Air", "Airs"))
    }

    @Test
    fun twoArtistsWithOneNameAreRefused() {
        assertNull(pick("Low", "Low", "LOW"))
    }

    @Test
    fun nothingFoundIsNothing() {
        assertNull(pick("Air"))
        // A name of nothing but punctuation agrees with nothing, not with every other such name.
        assertFalse(ArtistNames.same("!!!", "???"))
    }

    @Test
    fun placeholdersAreNoOneInParticular() {
        assertTrue(ArtistNames.placeholder(LocalLibrary.UNKNOWN))
        assertTrue(ArtistNames.placeholder("[Unknown Artist]"))
        assertTrue(ArtistNames.placeholder("Various Artists"))
        assertTrue(ArtistNames.placeholder("  "))
        assertFalse(ArtistNames.placeholder("The Unknowns"))
        assertFalse(ArtistNames.placeholder("Air"))
    }
}
