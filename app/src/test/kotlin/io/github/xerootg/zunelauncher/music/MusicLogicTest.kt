package io.github.xerootg.zunelauncher.music

import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.RepeatMode
import io.github.xerootg.zunelauncher.media.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MusicLogicTest {
    private fun id(kind: MediaId.Kind, key: Int) = MediaId("local", kind, key.toString())

    private fun track(key: Int, album: Int?, title: String = "song $key", artist: String = "artist") = Track(
        id = id(MediaId.Kind.Track, key),
        title = title,
        artist = artist,
        artistId = null,
        album = "album",
        albumId = album?.let { id(MediaId.Kind.Album, it) },
        disc = null,
        trackNumber = null,
        durationMs = 0,
        artwork = album?.let { "art/$it" },
        uri = "track/$key",
    )

    @Test
    fun formatsTimes() {
        assertEquals("0:00", formatTime(0))
        assertEquals("0:00", formatTime(-500))
        assertEquals("0:59", formatTime(59_999))
        assertEquals("3:07", formatTime(187_000))
        assertEquals("59:59", formatTime(3_599_000))
        assertEquals("1:02:45", formatTime(3_765_000))
    }

    @Test
    fun remainingTimeIsNegativeAndNeverBelowZero() {
        assertEquals("-2:41", formatRemaining(positionMs = 19_000, durationMs = 180_000))
        assertEquals("-0:00", formatRemaining(positionMs = 200_000, durationMs = 180_000))
        assertEquals("-0:00", formatRemaining(positionMs = 0, durationMs = 0))
    }

    @Test
    fun progressAndSeekStayInsideTheTrack() {
        assertEquals(0f, progressOf(5_000, 0), 0f)
        assertEquals(0.5f, progressOf(5_000, 10_000), 0f)
        assertEquals(1f, progressOf(20_000, 10_000), 0f)
        assertEquals(2_500L, seekTarget(0.25f, 10_000))
        assertEquals(0L, seekTarget(-1f, 10_000))
        assertEquals(10_000L, seekTarget(3f, 10_000))
        assertEquals(0L, seekTarget(0.5f, -1))
    }

    @Test
    fun nowPlayingLineIsArtistThenTitle() {
        assertEquals("artist – song 1", nowPlayingLine(track(1, 1)))
        assertEquals("song 1", nowPlayingLine(track(1, 1, artist = "")))
    }

    @Test
    fun positionLine() {
        assertEquals("3 of 12", positionLine(2, 12))
        assertEquals("", positionLine(0, 0))
        assertEquals("", positionLine(-1, 4))
    }

    @Test
    fun repeatCyclesOffAllOne() {
        assertEquals(RepeatMode.All, nextRepeat(RepeatMode.Off))
        assertEquals(RepeatMode.One, nextRepeat(RepeatMode.All))
        assertEquals(RepeatMode.Off, nextRepeat(RepeatMode.One))
    }

    @Test
    fun counts() {
        assertEquals("1 song", countOf(1, "song", "songs"))
        assertEquals("0 songs", countOf(0, "song", "songs"))
        assertEquals("12 albums", countOf(12, "album", "albums"))
    }

    @Test
    fun stripDirection() {
        assertEquals(1, stripDirection(2, 3, 10))
        assertEquals(1, stripDirection(0, 7, 10))
        assertEquals(-1, stripDirection(4, 1, 10))
        assertEquals(0, stripDirection(2, 2, 10))
        // Wrapping round under repeat all is one step, in the direction of travel.
        assertEquals(1, stripDirection(9, 0, 10))
        assertEquals(-1, stripDirection(0, 9, 10))
        // A new, shorter queue: plain order.
        assertEquals(-1, stripDirection(5, 0, 3))
    }

    @Test
    fun stripItemWrapsOnlyWhenTheQueueRepeats() {
        val queue = listOf("a", "b", "c")
        assertEquals("b", stripItem(queue, 1, RepeatMode.Off))
        assertNull(stripItem(queue, -1, RepeatMode.Off))
        assertNull(stripItem(queue, 3, RepeatMode.One))
        assertEquals("c", stripItem(queue, -1, RepeatMode.All))
        assertEquals("a", stripItem(queue, 3, RepeatMode.All))
        assertNull(stripItem(listOf("a"), 1, RepeatMode.All))
    }

    @Test
    fun skipTargetWrapsOnlyWhenTheQueueRepeats() {
        assertEquals(3, skipTarget(1, 2, 5, RepeatMode.Off))
        assertEquals(1, skipTarget(-1, 2, 5, RepeatMode.Off))
        assertNull(skipTarget(1, 4, 5, RepeatMode.Off))
        assertNull(skipTarget(-1, 0, 5, RepeatMode.One))
        assertEquals(0, skipTarget(1, 4, 5, RepeatMode.All))
        assertEquals(4, skipTarget(-1, 0, 5, RepeatMode.All))
        // A queue of one has nowhere else to go, repeating or not.
        assertNull(skipTarget(1, 0, 1, RepeatMode.All))
        assertNull(skipTarget(0, 2, 5, RepeatMode.All))
        assertNull(skipTarget(1, -1, 0, RepeatMode.All))
    }

    @Test
    fun sourceNameFollowsOnlyWhenGiven() {
        assertEquals("artist", withLabel("artist", null))
        assertEquals("artist · navidrome", withLabel("artist", "navidrome"))
    }

    @Test
    fun speedsStepRoundAndRead() {
        assertEquals(1.25f, nextSpeed(1f))
        assertEquals(0.75f, nextSpeed(2f))
        assertEquals(1f, nextSpeed(0.75f))
        // A speed from elsewhere goes back to normal.
        assertEquals(1f, nextSpeed(3.3f))
        assertEquals("1×", speedLabel(1f))
        assertEquals("1.25×", speedLabel(1.25f))
        assertEquals("1.5×", speedLabel(1.5f))
        assertEquals("0.75×", speedLabel(0.75f))
    }

    @Test
    fun inSpokenWordNextAlwaysJumpsAndPreviousOnceBegun() {
        assertEquals(Skips(previous = false, next = true), skipsAvailable(hasPrevious = true, positionMs = 0, upNextCount = 0, spoken = true))
        assertEquals(Skips(previous = true, next = true), skipsAvailable(hasPrevious = false, positionMs = 5, upNextCount = 0, spoken = true))
        assertEquals(Skips(previous = true, next = false), skipsAvailable(hasPrevious = true, positionMs = 0, upNextCount = 0))
    }
}
