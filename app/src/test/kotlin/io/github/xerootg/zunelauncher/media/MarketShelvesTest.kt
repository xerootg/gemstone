package io.github.xerootg.zunelauncher.media

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketShelvesTest {
    private fun album(name: String) = MarketAlbum(name, name, "Someone", null)

    /** A provider whose new releases are [answer] for each page asked, counting the asks. */
    private class Fake(override val id: String, val answer: suspend (PageAsk) -> MarketResult<MarketPage<MarketAlbum>>) :
        MarketProvider, MusicShelves {
        override val name = "name of $id"
        override val music: MusicShelves get() = this
        val asked = ArrayList<PageAsk>()

        override suspend fun newReleases(page: PageAsk): MarketResult<MarketPage<MarketAlbum>> {
            asked += page
            return answer(page)
        }
    }

    // A provider with no music at all.
    private val apps = object : MarketProvider {
        override val id = "apps"
        override val name = "Apps"
        override val apps = object : AppShelves {}
    }

    private val newReleases: ShelfAsk<MarketAlbum> = { provider, page -> provider.music?.newReleases(page) }

    private fun pages(vararg names: String, more: Boolean = false) = MarketResult.Found(MarketPage(names.map(::album), more))

    @Test
    fun partsKeepTheProvidersOrderAndLeaveOutThoseWithoutTheShelf() = runBlocking {
        // The first answers last, yet comes first.
        val slow = Fake("slow") { delay(50); pages("a1", "a2") }
        val quick = Fake("quick") { pages("b1") }
        val parts = gather(listOf(slow, apps, quick), PageAsk(0, 2), ask = newReleases)
        assertEquals(listOf("slow", "quick"), parts.map { it.provider.id })
        assertEquals(listOf("a1", "a2"), parts[0].items.map { it.title })
        assertEquals(listOf("b1"), parts[1].items.map { it.title })
    }

    @Test
    fun oneFailingProviderIsALineAndTheOthersStillShow() = runBlocking {
        val good = Fake("good") { pages("a1", more = true) }
        val throws = Fake("throws") { throw IllegalStateException("broken") }
        val away = Fake("away") { MarketResult.Refused(MarketTrouble.Unreachable) }
        val refuses = Fake("refuses") { NotOffered }
        val parts = gather(listOf(good, throws, away, refuses), PageAsk(), ask = newReleases)
        assertEquals(listOf("good", "throws", "away", "refuses"), parts.map { it.provider.id })
        assertEquals(listOf("a1"), parts[0].items.map { it.title })
        assertTrue(parts[0].more)
        assertNull(parts[0].trouble)
        assertEquals(MarketTrouble.Failed, parts[1].trouble)
        assertEquals(MarketTrouble.Unreachable, parts[2].trouble)
        assertEquals(MarketTrouble.NotOffered, parts[3].trouble)
        parts.drop(1).forEach {
            assertTrue(it.items.isEmpty())
            assertFalse(it.more)
        }
    }

    @Test
    fun aProviderThatNeverAnswersIsUnreachable() = runBlocking {
        val hangs = Fake("hangs") { awaitCancellation() }
        val good = Fake("good") { pages("a1") }
        val parts = gather(listOf(hangs, good), PageAsk(), timeoutMs = 100, ask = newReleases)
        assertEquals(MarketTrouble.Unreachable, parts[0].trouble)
        assertEquals(listOf("a1"), parts[1].items.map { it.title })
    }

    @Test
    fun cancellingThePageCancelsTheCalls() = runBlocking {
        var stopped = false
        val started = CompletableDeferred<Unit>()
        val hangs = Fake("hangs") {
            started.complete(Unit)
            try {
                awaitCancellation()
            } catch (e: CancellationException) {
                stopped = true
                throw e
            }
        }
        val reading = async { gather(listOf(hangs), PageAsk(), ask = newReleases) }
        started.await()
        reading.cancel()
        reading.join()
        assertTrue(stopped)
    }

    @Test
    fun moreReadsTheNextPageOfOneProviderOnly() = runBlocking {
        val first = Fake("first") { page -> if (page.from == 0) pages("a1", "a2", more = true) else pages("a3") }
        val second = Fake("second") { pages("b1", more = true) }
        val shelf = MarketShelf(listOf(first, second), count = 2, ask = newReleases)
        shelf.load()
        shelf.more("first")
        val parts = shelf.parts.value!!
        assertEquals(listOf("a1", "a2", "a3"), parts[0].items.map { it.title })
        assertFalse(parts[0].more)
        assertEquals(listOf(PageAsk(0, 2), PageAsk(2, 2)), first.asked)
        assertEquals(listOf(PageAsk(0, 2)), second.asked)
        // Nothing more to read: not asked again.
        shelf.more("first")
        assertEquals(2, first.asked.size)
    }

    @Test
    fun aFailedPageKeepsWhatWasReadAndIsAskedAgainFromWhereItStopped() = runBlocking {
        var down = false
        val flaky = Fake("flaky") { page ->
            if (down) MarketResult.Refused(MarketTrouble.Unreachable) else pages("a${page.from + 1}", more = true)
        }
        val shelf = MarketShelf(listOf(flaky), count = 1, ask = newReleases)
        shelf.load()
        down = true
        shelf.more("flaky")
        var part = shelf.parts.value!!.single()
        assertEquals(listOf("a1"), part.items.map { it.title })
        assertEquals(MarketTrouble.Unreachable, part.trouble)
        down = false
        shelf.more("flaky")
        part = shelf.parts.value!!.single()
        assertEquals(listOf("a1", "a2"), part.items.map { it.title })
        assertNull(part.trouble)
        assertEquals(listOf(PageAsk(0, 1), PageAsk(1, 1), PageAsk(1, 1)), flaky.asked)
    }

    @Test
    fun aPageThatSaysWhereTheNextStartsIsReadOnFromThere() = runBlocking {
        // Each page of two was three places of the provider's: one was left out.
        val skips = Fake("skips") { page ->
            MarketResult.Found(MarketPage(listOf(album("a${page.from}"), album("b${page.from}")), more = page.from == 0, next = page.from + 3))
        }
        val shelf = MarketShelf(listOf(skips), count = 2, ask = newReleases)
        shelf.load()
        shelf.more("skips")
        assertEquals(listOf(PageAsk(0, 2), PageAsk(3, 2)), skips.asked)
        val part = shelf.parts.value!!.single()
        assertEquals(listOf("a0", "b0", "a3", "b3"), part.items.map { it.title })
        assertEquals(6, part.next)
    }

    @Test
    fun askingForMoreTwiceAtOnceAsksOnce() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val slow = Fake("slow") { page ->
            if (page.from > 0) gate.await()
            pages("a${page.from}", more = true)
        }
        val shelf = MarketShelf(listOf(slow), count = 1, ask = newReleases)
        shelf.load()
        val one = async { shelf.more("slow") }
        val two = async { shelf.more("slow") }
        // Both have run up to the read or past it before the read answers.
        yield()
        assertTrue(shelf.parts.value!!.single().loading)
        gate.complete(Unit)
        one.await()
        two.await()
        assertEquals(listOf(PageAsk(0, 1), PageAsk(1, 1)), slow.asked)
        assertEquals(listOf("a0", "a1"), shelf.parts.value!!.single().items.map { it.title })
        assertFalse(shelf.parts.value!!.single().loading)
    }

    @Test
    fun aShelfNotOfferedIsNotAskedAgain() = runBlocking {
        val refuses = Fake("refuses") { NotOffered }
        val shelf = MarketShelf(listOf(refuses), ask = newReleases)
        shelf.load()
        shelf.more("refuses")
        assertEquals(1, refuses.asked.size)
    }

    @Test
    fun readingAgainKeepsWhatIsShownUntilTheNewReadIsInAndReadsAsFar() = runBlocking {
        var edition = "a"
        val gate = CompletableDeferred<Unit>()
        val changes = Fake("changes") { page ->
            if (edition == "b") gate.await()
            MarketResult.Found(MarketPage((page.from until page.from + page.count).map { album("$edition$it") }, more = true))
        }
        val shelf = MarketShelf(listOf(changes), count = 2, ask = newReleases)
        shelf.load()
        shelf.more("changes")
        edition = "b"
        val again = async { shelf.reload() }
        yield()
        // Still the old read, whole, while the new one is out.
        assertEquals(listOf("a0", "a1", "a2", "a3"), shelf.parts.value!!.single().items.map { it.title })
        gate.complete(Unit)
        again.await()
        assertEquals(listOf("b0", "b1", "b2", "b3"), shelf.parts.value!!.single().items.map { it.title })
        assertEquals(PageAsk(0, 4), changes.asked.last())
    }

    @Test
    fun aPageReadForTheOldCopyIsDroppedWhenTheShelfIsReadAgain() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val slow = Fake("slow") { page ->
            if (page.from > 0) gate.await()
            pages("a${page.from}", more = true)
        }
        val shelf = MarketShelf(listOf(slow), count = 1, ask = newReleases)
        shelf.load()
        val more = async { shelf.more("slow") }
        yield()
        shelf.reload()
        gate.complete(Unit)
        more.await()
        assertEquals(listOf("a0"), shelf.parts.value!!.single().items.map { it.title })
        assertFalse(shelf.parts.value!!.single().loading)
    }
}
