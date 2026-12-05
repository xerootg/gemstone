package io.github.xerootg.zunelauncher.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LateAddressTest {
    @Test
    fun mediaAddressGivesBackItsId() {
        val id = MediaId("subsonic-ab12", MediaId.Kind.Track, "odd/key?with=things#and:colons")
        val address = LateAddress.media(id)
        assertTrue(address.startsWith("zunemedia:"))
        assertEquals(id, LateAddress.mediaOf(address))
        assertTrue(LateAddress.isLate(address))
    }

    @Test
    fun artAddressGivesBackSourceAndKey() {
        val address = LateAddress.art("subsonic-ab12", "al-1:x")
        assertEquals("subsonic-ab12", LateAddress.artSourceOf(address))
        assertEquals("al-1:x", LateAddress.artKeyOf(address))
        assertNull(LateAddress.mediaOf(address))
    }

    @Test
    fun otherAddressesAreNotLate() {
        assertFalse(LateAddress.isLate("content://media/external/audio/media/5"))
        assertNull(LateAddress.mediaOf("https://example.org/stream"))
        assertNull(LateAddress.artSourceOf("zuneart:%ZZ"))
        assertNull(LateAddress.artSourceOf("zuneart:nocolon"))
    }
}
