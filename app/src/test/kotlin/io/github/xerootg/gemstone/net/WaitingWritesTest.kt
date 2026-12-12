package io.github.xerootg.gemstone.net

import io.github.xerootg.gemstone.backup.MapBlobs
import kotlinx.serialization.builtins.serializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WaitingWritesTest {
    private val blobs = MapBlobs()
    private val waiting = WaitingWrites(blobs, "w.json", Int.serializer())

    @Test
    fun theLatestChangeToAKeyStandsInTheOrderFirstMadeAndOutlivesTheStore() {
        waiting.put("a", 1)
        waiting.put("b", 2)
        waiting.put("a", 3)
        assertEquals(listOf("a" to 3, "b" to 2), WaitingWrites(blobs, "w.json", Int.serializer()).all().toList())
    }

    @Test
    fun aChangeGoesOnlyWhileItIsStillTheOneWaiting() {
        waiting.put("a", 1)
        waiting.put("a", 2)
        // The one sent was 1; 2 was made meanwhile and stays.
        waiting.remove("a", 1)
        assertEquals(mapOf("a" to 2), waiting.all())
        waiting.remove("a", 2)
        assertEquals(emptyMap<String, Int>(), waiting.all())
        // Nothing left, nothing kept.
        assertNull(blobs.read("w.json"))
    }

    @Test
    fun clearingOrADamagedFileLeavesNothingWaiting() {
        waiting.put("a", 1)
        waiting.clear()
        assertEquals(emptyMap<String, Int>(), waiting.all())
        blobs.write("w.json", "not json")
        assertEquals(emptyMap<String, Int>(), waiting.all())
    }
}
