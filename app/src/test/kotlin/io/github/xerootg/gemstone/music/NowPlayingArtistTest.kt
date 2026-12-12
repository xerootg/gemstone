package io.github.xerootg.gemstone.music

import io.github.xerootg.gemstone.media.Artist
import io.github.xerootg.gemstone.media.MediaId
import io.github.xerootg.gemstone.media.Playable
import io.github.xerootg.gemstone.motion.Away
import io.github.xerootg.gemstone.motion.Settle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** Now playing's artist name, which opens the artist's page, and the lines around it. */
class NowPlayingArtistTest {
    private fun song(artist: String, source: String = "local", spoken: Boolean = false) = object : Playable {
        override val id = MediaId(source, MediaId.Kind.Track, "1")
        override val title = "song"
        override val subtitle = artist
        override val artwork: String? = null
        override val uri = ""
        override val durationMs = 0L
        override val spoken = spoken
    }

    private fun artist(name: String, source: String = "local", key: String = name) = Artist(MediaId(source, MediaId.Kind.Artist, key), name, 1, 1)

    @Test
    fun theArtistIsFoundByNameInTheSongsOwnSource() {
        val beatles = artist("The Beatles")
        assertEquals(beatles, artistFor(song("beatles"), listOf(artist("Wings"), beatles)))
        // One of the same name on another server is not this song's artist.
        assertNull(artistFor(song("Beatles"), listOf(artist("The Beatles", source = "server"))))
    }

    @Test
    fun noPageIsGuessedForAnAmbiguousUnnamedOrSpokenArtist() {
        assertNull(artistFor(song("Nirvana"), listOf(artist("Nirvana", key = "a"), artist("Nirvana", key = "b"))))
        assertNull(artistFor(song("Various Artists"), listOf(artist("Various Artists"))))
        assertNull(artistFor(song("A Reader", spoken = true), listOf(artist("A Reader"))))
        assertNull(artistFor(song("Someone"), emptyList()))
    }

    /** No line on now playing, the reason line and noise control included, steps its type down to fit. */
    @Test
    fun nowPlayingNeverShrinksTextToFit() {
        val root = File("src/main/kotlin/io/github/xerootg/gemstone")
        assertFalse("TextAutoSize" in File(root, "music/NowPlayingScreen.kt").readText())
        val views = File(root, "earbuds/EarbudsViews.kt").readText()
        val toggle = views.substringAfter("fun EarbudsNoiseToggle(").substringBefore("\n}\n")
        assertFalse("TextAutoSize" in toggle)
        assertFalse("TextAlign.End" in toggle)
    }

    /** Coming back from the song list, the text and the back button land slightly downward. */
    @Test
    fun returningTheTextAndBackButtonStartALittleAboveTheirPlaces() {
        val text = TextMoves.enterBack!!
        assertEquals(Away(y = -10f, z = -300f), text.away)
        assertEquals(Settle.Standard, text.easing)
        val back = BackMoves.enterBack!!
        assertEquals(Away(y = -8f, z = -300f), back.away)
        assertEquals(Settle.Soft, back.easing)
    }
}
