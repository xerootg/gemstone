package io.github.xerootg.gemstone.market

import io.github.xerootg.gemstone.media.MarketAlbum
import io.github.xerootg.gemstone.media.MarketPage
import io.github.xerootg.gemstone.media.MarketProvider
import io.github.xerootg.gemstone.media.MarketResult
import io.github.xerootg.gemstone.media.MusicShelves
import io.github.xerootg.gemstone.media.MarketShelf
import io.github.xerootg.gemstone.media.PageAsk
import io.github.xerootg.gemstone.media.ShelfAsk
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class KeptShelfTest {
    /**
     * A provider whose reads carry on after being called off, as a blocking network read does.
     * The first read holds until [release]; later ones take a moment. It counts how many are out
     * at once and names each answer by its turn.
     */
    private class Slow : MarketProvider, MusicShelves {
        override val id = "slow"
        override val name = "Slow"
        override val music: MusicShelves get() = this
        val asked = AtomicInteger()
        val out = AtomicInteger()
        val mostOut = AtomicInteger()
        val release = CompletableDeferred<Unit>()

        override suspend fun newReleases(page: PageAsk): MarketResult<MarketPage<MarketAlbum>> {
            val turn = asked.incrementAndGet()
            withContext(NonCancellable) {
                mostOut.accumulateAndGet(out.incrementAndGet(), ::maxOf)
                if (turn == 1) release.await() else delay(10)
                out.decrementAndGet()
            }
            return MarketResult.Found(MarketPage(listOf(MarketAlbum("read $turn", "read $turn", "Someone", null)), more = false))
        }
    }

    private val newReleases: ShelfAsk<MarketAlbum> = { provider, page -> provider.music?.newReleases(page) }

    @Test
    fun rereadsInARowTakeTurnsAndTheLastOneShows() = runBlocking {
        val slow = Slow()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val kept = KeptShelf(MarketShelf(listOf(slow), ask = newReleases), scope, readAt = 0)
        // The first read, and once it is asking, two re-reads for newer copies before it answers.
        kept.start()
        withTimeout(5_000) { while (slow.out.get() == 0) delay(1) }
        kept.readFor(1)
        kept.readFor(2)
        // Only now does the first read answer, so both re-reads were asked for while it was out.
        slow.release.complete(Unit)
        withTimeout(5_000) { scope.coroutineContext.job.children.toList().joinAll() }
        // A read called off still finishes its ask, yet the next waited for it rather than overlapping.
        assertEquals(1, slow.mostOut.get())
        // The middle re-read was called off before its turn and never asked.
        assertEquals(2, slow.asked.get())
        assertEquals(listOf("read 2"), kept.shelf.parts.value?.single()?.items?.map { it.title })
    }
}
