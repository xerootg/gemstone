package io.github.xerootg.zunelauncher.data

import io.github.xerootg.zunelauncher.backup.MapBlobs
import io.github.xerootg.zunelauncher.sources.feeds.Blobs
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinQueueTest {
    private val blobs = MapBlobs()
    private var home = false
    private val told = mutableListOf<String>()

    // A new queue over the same storage is what the next start of the process makes.
    private fun start() = PinQueue(blobs, { home }, { told += it; true })

    @Test
    fun `an imported pin survives the process ending before the launcher is home, and is told once it is`() {
        start().apply {
            addAll(listOf("org.example/.Chat#0", "org.example/.Mail#0"))
            flush()
        }
        assertTrue(told.isEmpty())

        // The process ends; the next start still has both waiting.
        val next = start()
        next.flush()
        assertTrue(told.isEmpty())
        home = true
        next.flush()
        assertEquals(listOf("org.example/.Chat#0", "org.example/.Mail#0"), told.sorted())

        // Told once: a later start has nothing left.
        told.clear()
        start().flush()
        assertTrue(told.isEmpty())
        assertTrue(blobs.map.isEmpty())
    }

    @Test
    fun `a pin changed while not home waits across a restart, and one told at once never waits`() {
        start().keep("org.example/.Chat#0")
        home = true
        start().apply {
            keep("org.example/.Mail#0")
            assertEquals(listOf("org.example/.Mail#0"), told)
            flush()
        }
        assertEquals(listOf("org.example/.Mail#0", "org.example/.Chat#0"), told)
        assertTrue(blobs.map.isEmpty())
    }

    @Test
    fun `an app stays waiting when telling the system is cut short`() {
        home = true
        val failing = PinQueue(blobs, { home }, { error("process ended") })
        failing.addAll(listOf("org.example/.Chat#0"))
        assertTrue(runCatching { failing.flush() }.isFailure)
        start().flush()
        assertEquals(listOf("org.example/.Chat#0"), told)
    }

    @Test
    fun `a queue that cannot be read starts empty`() {
        blobs.write(PinQueue.NAME, "not a list")
        home = true
        start().flush()
        assertTrue(told.isEmpty())
    }

    @Test
    fun `storage that cannot be read or written leaves the queue working in memory, and says so`() {
        val broken = object : Blobs {
            override fun read(name: String): String = throw IOException("disk")
            override fun has(name: String) = false
            override fun write(name: String, text: String?) = throw IOException("disk full")
        }
        val warned = mutableListOf<String>()
        val queue = PinQueue(broken, { home }, { told += it; true }, warn = { warned += it })
        queue.addAll(listOf("org.example/.Chat#0"))
        queue.keep("org.example/.Mail#0")
        home = true
        queue.flush()
        assertEquals(listOf("org.example/.Chat#0", "org.example/.Mail#0"), told.sorted())
        assertTrue(warned.isNotEmpty())
        assertTrue(warned.all { "disk" !in it })
    }

    @Test
    fun `an app the system cannot take now stays waiting, even across a restart, until it can`() {
        home = true
        var locked = true
        val queue = PinQueue(blobs, { home }, { told += it; !locked })
        queue.keep("org.example/.Work#10")
        assertEquals(listOf("org.example/.Work#10"), told)
        assertTrue(blobs.map.isNotEmpty())
        locked = false
        told.clear()
        start().flush()
        assertEquals(listOf("org.example/.Work#10"), told)
        assertTrue(blobs.map.isEmpty())
    }

    @Test
    fun `an app being told is kept first, so a process ending part way tells it at the next start`() {
        home = true
        val failing = PinQueue(blobs, { home }, { error("process ended") })
        assertTrue(runCatching { failing.keep("org.example/.Chat#0") }.isFailure)
        start().flush()
        assertEquals(listOf("org.example/.Chat#0"), told)
    }

    @Test
    fun `a batch of apps costs the same few writes and one readiness check, however many there are`() {
        for (count in listOf(1, 40)) {
            var writes = 0
            var checks = 0
            val counting = object : Blobs by MapBlobs() {
                override fun write(name: String, text: String?) {
                    writes++
                }
            }
            val queue = PinQueue(counting, { checks++; true }, { true })
            queue.addAll((1..count).map { "org.example/.App$it#0" })
            queue.flush()
            assertEquals("$count apps", 2, writes)
            assertEquals("$count apps", 1, checks)
        }
    }

    @Test
    fun `a write waiting takes the newest set, and none is made when that is what is stored`() {
        home = true
        val later = mutableListOf<Runnable>()
        val queue = PinQueue(blobs, { home }, { told += it; true }, { later += it })
        // Kept and told before the disk is reached: the file never changes.
        queue.keep("org.example/.Chat#0")
        later.forEach(Runnable::run)
        later.clear()
        assertEquals(listOf("org.example/.Chat#0"), told)
        assertTrue(blobs.map.isEmpty())

        // Kept while not home: the write that follows holds it.
        home = false
        queue.keep("org.example/.Mail#0")
        queue.addAll(listOf("org.example/.Maps#0"))
        assertEquals(1, later.size)
        later.forEach(Runnable::run)
        told.clear()
        home = true
        start().flush()
        assertEquals(listOf("org.example/.Mail#0", "org.example/.Maps#0"), told.sorted())
    }

    @Test
    fun `pins kept now are on disk before the call returns, whatever writes wait`() {
        val later = mutableListOf<Runnable>()
        val queue = PinQueue(blobs, { home }, { told += it; true }, { later += it })
        queue.keep("org.example/.Chat#0")
        // One already waiting, its write not run yet, is written too.
        queue.addAllNow(listOf("org.example/.Chat#0"))
        assertTrue(blobs.map.isNotEmpty())
        queue.addAllNow(listOf("org.example/.Mail#0"))
        // The process ends before any waiting write runs: the next start still has both.
        home = true
        start().flush()
        assertEquals(listOf("org.example/.Chat#0", "org.example/.Mail#0"), told.sorted())
        later.forEach(Runnable::run)
    }
}
