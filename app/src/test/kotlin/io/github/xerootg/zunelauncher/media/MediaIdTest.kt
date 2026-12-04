package io.github.xerootg.zunelauncher.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaIdTest {
    @Test
    fun roundTrips() {
        val id = MediaId("local", MediaId.Kind.Track, "1234")
        assertEquals("local:track:1234", id.encoded)
        assertEquals(id, MediaId.decode(id.encoded))
    }

    @Test
    fun keyMayContainSeparators() {
        val id = MediaId("subsonic", MediaId.Kind.Album, "al-9:x/y:z")
        assertEquals(id, MediaId.decode(id.encoded))
    }

    @Test
    fun sameKeyInTwoSourcesDiffers() {
        val a = MediaId("local", MediaId.Kind.Album, "42")
        val b = MediaId("jellyfin", MediaId.Kind.Album, "42")
        assertNotEquals(a, b)
        assertNotEquals(a.encoded, b.encoded)
    }

    @Test
    fun rejectsMalformedText() {
        assertNull(MediaId.decode(""))
        assertNull(MediaId.decode("local:track"))
        assertNull(MediaId.decode(":track:1"))
        assertNull(MediaId.decode("local:podcast:1"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun sourceNameCannotHoldTheSeparator() {
        MediaId("a:b", MediaId.Kind.Track, "1")
    }
}
