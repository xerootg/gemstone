package io.github.xerootg.zunelauncher.scrobbling

import io.github.xerootg.zunelauncher.sources.feeds.Blobs
import io.github.xerootg.zunelauncher.sources.feeds.MemoryBlobs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ListenQueueTest {
    @Test
    fun keepsOrderAndSurvivesARestart() {
        val blobs = MemoryBlobs()
        val queue = ListenQueue(blobs)
        (1..5).forEach { queue.add(listen(it)) }
        assertEquals((1..3).map(::listen), queue.oldest(3))
        val again = ListenQueue(blobs)
        again.load()
        assertEquals(5, again.count.value)
        assertEquals((1..5).map(::listen), again.oldest(10))
    }

    @Test
    fun fullDropsTheOldest() {
        val queue = ListenQueue(MemoryBlobs(), cap = 3)
        (1..5).forEach { queue.add(listen(it)) }
        assertEquals((3..5).map(::listen), queue.oldest(10))
    }

    @Test
    fun removesWhatWasSentWhereverItIsNow() {
        val queue = ListenQueue(MemoryBlobs(), cap = 3)
        (1..3).forEach { queue.add(listen(it)) }
        val sending = queue.oldest(2)
        // While those were out, a new listen pushed the oldest off.
        queue.add(listen(4))
        queue.remove(sending)
        assertEquals(listOf(listen(3), listen(4)), queue.oldest(10))
    }

    @Test
    fun theFileHoldsOnlyWhatIsSent() {
        val blobs = MemoryBlobs()
        val queue = ListenQueue(blobs)
        queue.add(Listen("song", "artist", listenedAt = 1_700_000_000))
        val text = blobs.texts.values.single()
        assertEquals("""[{"track":"song","artist":"artist","listenedAt":1700000000}]""", text)
        queue.remove(queue.oldest(1))
        // Nothing waiting leaves no file.
        assertTrue(blobs.texts.isEmpty())
        queue.add(listen(1))
        queue.clear()
        assertFalse(blobs.texts.isNotEmpty())
    }

    @Test
    fun aListenTheFileCouldNotTakeIsNotHeldForSending() {
        val blobs = MemoryBlobs()
        val queue = ListenQueue(blobs)
        queue.add(listen(1))
        val full = object : Blobs by blobs {
            override fun write(name: String, text: String?) = throw IOException("no space")
        }
        val failing = ListenQueue(full)
        failing.load()
        assertTrue(runCatching { failing.add(listen(2)) }.isFailure)
        assertEquals(listOf(listen(1)), failing.oldest(10))
    }
}
