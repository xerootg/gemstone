package io.github.xerootg.gemstone.net

import io.github.xerootg.gemstone.backup.MapBlobs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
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

    @Test
    fun whatWaitedIsOfferedAtTheStartWhenBackAndNowAndThenWhileOnlineButNeverWithNoNetwork() = runTest {
        val network = FakeNetwork(Reach.Internet)
        var offered = 0
        val watching = CoroutineScope(coroutineContext + Job())
        network.sendWaitingNowAndThen(watching, everyMs = 60_000) { offered++ }
        runCurrent()
        assertEquals(1, offered)
        // A server down while the phone stays online: offered again after a while all the same.
        advanceTimeBy(60_001)
        assertEquals(2, offered)
        network.reach.value = Reach.None
        advanceTimeBy(180_000)
        assertEquals(2, offered)
        network.reach.value = Reach.Local
        runCurrent()
        assertEquals(3, offered)
        watching.coroutineContext[Job]!!.cancel()
    }
}
