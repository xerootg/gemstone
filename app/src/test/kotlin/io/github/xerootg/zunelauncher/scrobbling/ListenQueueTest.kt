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
    fun settlingTakesOutWhatWasSentWhereverItIsNow() {
        val queue = ListenQueue(MemoryBlobs(), cap = 3)
        (1..3).forEach { queue.add(listen(it)) }
        assertEquals(listOf(listen(1), listen(2)), queue.out(2))
        // While those were out, a new listen pushed the oldest off.
        queue.add(listen(4))
        queue.settle(gone = true)
        assertEquals(listOf(listen(3), listen(4)), queue.oldest(10))
    }

    @Test
    fun whatDidNotGoStaysInOrder() {
        val queue = ListenQueue(MemoryBlobs())
        (1..3).forEach { queue.add(listen(it)) }
        queue.out(2)
        queue.settle(gone = false)
        assertEquals((1..3).map(::listen), queue.out(10))
    }

    @Test
    fun theFileHoldsOnlyWhatIsSent() {
        val blobs = MemoryBlobs()
        val queue = ListenQueue(blobs)
        queue.add(Listen("song", "artist", listenedAt = 1_700_000_000))
        val text = blobs.texts.values.single()
        assertEquals("""{"listens":[{"track":"song","artist":"artist","listenedAt":1700000000}]}""", text)
        queue.out(1)
        // Only how many are out is added.
        assertEquals("""{"listens":[{"track":"song","artist":"artist","listenedAt":1700000000}],"out":1}""", blobs.texts.values.single())
        queue.settle(gone = true)
        // Nothing waiting leaves no file.
        assertTrue(blobs.texts.isEmpty())
        queue.add(listen(1))
        queue.clear()
        assertFalse(blobs.texts.isNotEmpty())
    }

    @Test
    fun aBatchLeftOutByAnEarlierRunIsDroppedNotSentAgain() {
        val blobs = MemoryBlobs()
        val queue = ListenQueue(blobs)
        (1..5).forEach { queue.add(listen(it)) }
        queue.out(2)
        // The process is killed before the answer: a new run reads the same file.
        val again = ListenQueue(blobs)
        again.load()
        assertEquals(3, again.count.value)
        assertEquals((3..5).map(::listen), again.out(10))
    }

    @Test
    fun nothingMoreGoesOutWhileABatchIsOnItsWay() {
        val queue = ListenQueue(MemoryBlobs())
        (1..5).forEach { queue.add(listen(it)) }
        queue.out(2)
        // Not settled yet: giving those again, or the next ones, would put a listen on its way twice.
        assertEquals(emptyList<Listen>(), queue.out(10))
        queue.settle(gone = true)
        assertEquals((3..5).map(::listen), queue.out(10))
    }

    @Test
    fun readingTheQueueWhileABatchIsOnItsWayKeepsIt() {
        val queue = ListenQueue(MemoryBlobs())
        (1..60).forEach { queue.add(listen(it)) }
        assertEquals(50, queue.out(50).size)
        // The scrobbling page opens, or a playback service starts, during the send.
        queue.load()
        assertEquals(60, queue.count.value)
        // The service said it did not take them.
        queue.settle(gone = false)
        assertEquals(60, queue.count.value)
        assertEquals((1..50).map(::listen), queue.out(50))
    }

    @Test
    fun aBatchLeftOutIsDroppedFromTheFileAsSoonAsItIsRead() {
        val blobs = MemoryBlobs()
        val before = ListenQueue(blobs)
        (1..60).forEach { before.add(listen(it)) }
        before.out(50)
        val again = ListenQueue(blobs)
        again.load()
        assertEquals(10, again.count.value)
        // Written back without them, so the file no longer says anything is out.
        assertEquals(10, ListenQueue(blobs).also { it.load() }.count.value)
        assertFalse(blobs.texts.values.single().contains("\"out\""))
    }

    @Test
    fun aSentBatchTheFileCouldNotForgetIsNotSentAgainAfterARestart() {
        val blobs = MemoryBlobs()
        val before = ListenQueue(blobs)
        (1..3).forEach { before.add(listen(it)) }
        var full = false
        val filling = object : Blobs by blobs {
            override fun write(name: String, text: String?) = if (full) throw IOException("no space") else blobs.write(name, text)
        }
        val queue = ListenQueue(filling)
        queue.out(2)
        full = true
        // The service took them, but storage filled up before the file could say so.
        assertTrue(runCatching { queue.settle(gone = true) }.isFailure)
        assertEquals(listOf(listen(3)), queue.oldest(10))
        assertEquals(listOf(listen(3)), ListenQueue(blobs).out(10))
    }

    @Test
    fun aBatchThatCannotBeWrittenDownAsOutIsNotGiven() {
        val blobs = MemoryBlobs()
        ListenQueue(blobs).add(listen(1))
        val full = object : Blobs by blobs {
            override fun write(name: String, text: String?) = throw IOException("no space")
        }
        val queue = ListenQueue(full)
        assertTrue(runCatching { queue.out(10) }.isFailure)
        assertEquals(listOf(listen(1)), ListenQueue(blobs).out(10))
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
