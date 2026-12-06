package io.github.xerootg.zunelauncher.media

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Starting mixes and keeping one going, against a made-up catalogue. */
class MixesTest {
    private fun song(source: String, key: String, title: String = key, artist: String = "Air") =
        Track(MediaId(source, MediaId.Kind.Track, key), title, artist, null, "", null, null, null, 0, null, "late:$key")

    private fun mixSongs(vararg keys: String) = keys.map { song(Catalogue.ID, it) }

    /** A catalogue that makes mixes, answering from what each test sets, and noting every ask. */
    private class Catalogue : MarketProvider, MusicMixes {
        override val id = ID
        override val name = "Catalogue"
        override val mixes: MusicMixes get() = this
        val asked = mutableListOf<String>()
        var first: MarketResult<MarketMix?> = MarketResult.Found(null)
        val more = ArrayDeque<MarketResult<MarketMix>>()

        /** When set, asking for more waits until it completes, as on a slow network. */
        var slow: CompletableDeferred<Unit>? = null

        override suspend fun songMix(key: String): MarketResult<MarketMix> {
            asked += "song $key"
            return when (val answer = first) {
                is MarketResult.Refused -> answer
                is MarketResult.Found -> MarketResult.Found(answer.value ?: MarketMix(emptyList(), more = null))
            }
        }
        override suspend fun matchedSongMix(title: String, artist: String) = first.also { asked += "match $title / $artist" }
        override suspend fun artistMix(name: String) = first.also { asked += "artist $name" }
        override suspend fun moreMix(token: String): MarketResult<MarketMix> {
            asked += "more $token"
            slow?.await()
            return more.removeFirst()
        }

        companion object {
            const val ID = "catalogue"
        }
    }

    private val catalogue = Catalogue()
    private val market = MutableStateFlow<List<MarketProvider>>(listOf(catalogue))
    private val queue = MutableStateFlow<List<Playable>>(emptyList())
    private val plays = MutableStateFlow(0L)
    private val appended = mutableListOf<List<Playable>>()
    private val mixes = Mixes(market, queue, plays, { appended += it }, Dispatchers.Unconfined)

    /** The owner plays [songs]: the queue is replaced, as the player counts. */
    private fun ownerPlays(songs: List<Playable>) {
        plays.value++
        queue.value = songs
    }

    /** Starts a mix of Air and plays it as a screen would; the queue catches up when a test says. */
    private suspend fun startMix() {
        mixes.play(mixes.start(MixSeed.Artist("Air")) as MixStart.Started) { plays.value++ }
    }

    /** The player's queue becomes [songs], playing at [index], and the mix looks at it. */
    private suspend fun at(songs: List<Playable>, index: Int) {
        queue.value = songs
        mixes.topUp(index)
    }

    @Test
    fun aCataloguesOwnSongIsItsSeedAndAnyOtherIsMatchedByName() = runBlocking {
        catalogue.first = MarketResult.Found(MarketMix(mixSongs("a", "b"), more = "t1"))
        assertTrue(mixes.start(MixSeed.Song(song(Catalogue.ID, "a"))) is MixStart.Started)
        mixes.start(MixSeed.Song(song("phone", "42", title = "Sexy Boy", artist = "Air")))
        mixes.start(MixSeed.Artist("Air"))
        assertEquals(listOf("song a", "match Sexy Boy / Air", "artist Air"), catalogue.asked)
    }

    @Test
    fun noSureMatchAndAnEmptyMixAndAFailureEachSaySo() = runBlocking {
        catalogue.first = MarketResult.Found(null)
        assertEquals(MixStart.NoMatch("Catalogue"), mixes.start(MixSeed.Artist("Air")))
        catalogue.first = MarketResult.Found(MarketMix(emptyList(), more = null))
        assertEquals(MixStart.Empty("Catalogue"), mixes.start(MixSeed.Artist("Air")))
        catalogue.first = MarketResult.Refused(MarketTrouble.NeedsUpdate)
        assertEquals(MixStart.Refused("Catalogue", MarketTrouble.NeedsUpdate), mixes.start(MixSeed.Artist("Air")))
    }

    @Test
    fun switchedOffNothingIsAsked() = runBlocking {
        market.value = emptyList()
        assertEquals(MixStart.Off, mixes.start(MixSeed.Artist("Air")))
        assertEquals(MixStart.Off, mixes.start(MixSeed.Song(song("phone", "1"))))
        assertTrue(catalogue.asked.isEmpty())
    }

    @Test
    fun moreIsAskedForAsTheMixNearsItsEndAndAddedOnce() = runBlocking {
        val first = mixSongs("a", "b", "c", "d", "e")
        catalogue.first = MarketResult.Found(MarketMix(first, more = "t1"))
        startMix()
        // Plenty left: nothing asked.
        at(first, 0)
        at(first, 1)
        assertTrue(appended.isEmpty())
        // Fewer than three left after the one playing: the next piece, less what is queued already.
        catalogue.more += MarketResult.Found(MarketMix(mixSongs("e", "f", "g"), more = "t2"))
        at(first, 2)
        assertEquals(listOf(listOf("f", "g")), appended.map { list -> list.map { it.id.key } })
        // Until the queue shows what was added, nothing more is asked.
        at(first, 3)
        assertEquals(listOf("artist Air", "more t1"), catalogue.asked)
        // Once it does, the mix goes on from its new end.
        val longer = first + appended.single()
        catalogue.more += MarketResult.Found(MarketMix(mixSongs("h"), more = null))
        at(longer, 5)
        assertEquals(listOf("artist Air", "more t1", "more t2"), catalogue.asked)
        // No token handed out: the mix has no more, and nothing is asked again.
        val longest = longer + appended.last()
        at(longest, 7)
        assertEquals(3, catalogue.asked.size)
    }

    @Test
    fun aMixEndsWhenSomethingElseIsPlayed() = runBlocking {
        val first = mixSongs("a", "b", "c")
        catalogue.first = MarketResult.Found(MarketMix(first, more = "t1"))
        startMix()
        at(mixSongs("a"), 0) // The queue has not caught up yet: still going.
        catalogue.more += MarketResult.Found(MarketMix(mixSongs("d"), more = "t2"))
        at(first, 1)
        assertEquals(1, appended.size)
        val other = listOf(song("phone", "1"), song("phone", "2"))
        // Its new end shows, with plenty before it: nothing asked.
        at(first + appended.single(), 0)
        ownerPlays(other)
        at(other, 1)
        at(other, 1)
        assertEquals(listOf("artist Air", "more t1"), catalogue.asked)
    }

    @Test
    fun moreThatArrivesAfterSomethingElseWasPlayedIsDropped() = runBlocking {
        val first = mixSongs("a", "b", "c")
        catalogue.first = MarketResult.Found(MarketMix(first, more = "t1"))
        startMix()
        catalogue.more += MarketResult.Found(MarketMix(mixSongs("d", "e"), more = "t2"))
        catalogue.more += MarketResult.Found(MarketMix(mixSongs("f"), more = "t3"))
        val gate = CompletableDeferred<Unit>().also { catalogue.slow = it }
        val asking = launch(start = CoroutineStart.UNDISPATCHED) { at(first, 1) }
        // The owner plays an album while the catalogue is still being asked.
        val album = listOf(song("phone", "1"), song("phone", "2"))
        ownerPlays(album)
        gate.complete(Unit)
        asking.join()
        assertTrue(appended.isEmpty())
        // The mix is over: its songs are gone, and nothing more is asked for it.
        catalogue.slow = null
        at(album, 1)
        assertEquals(listOf("artist Air", "more t1"), catalogue.asked)
    }

    @Test
    fun aMixWhoseCatalogueIsSwitchedOffAsksNothingMore() = runBlocking {
        val first = mixSongs("a", "b")
        catalogue.first = MarketResult.Found(MarketMix(first, more = "t1"))
        startMix()
        market.value = emptyList()
        at(first, 1)
        // Switched on again, the mix it ended stays over.
        market.value = listOf(catalogue)
        catalogue.more += MarketResult.Found(MarketMix(mixSongs("c"), more = "t2"))
        at(first, 1)
        assertEquals(listOf("artist Air"), catalogue.asked)
    }

    @Test
    fun aCatalogueOutOfReachIsAskedAgainAtTheNextSongButOneThatNeedsAnUpdateIsNot() = runBlocking {
        val first = mixSongs("a", "b", "c")
        catalogue.first = MarketResult.Found(MarketMix(first, more = "t1"))
        startMix()
        catalogue.more += MarketResult.Refused(MarketTrouble.Unreachable)
        catalogue.more += MarketResult.Refused(MarketTrouble.NeedsUpdate)
        at(first, 1)
        at(first, 2)
        at(first, 2)
        assertEquals(listOf("artist Air", "more t1", "more t1"), catalogue.asked)
        assertTrue(appended.isEmpty())
    }

    @Test
    fun onlyTheMixsOwnSongsCountAndTakingOneOutDoesNotEndIt() = runBlocking {
        val first = mixSongs("a", "b", "c", "d", "e")
        catalogue.first = MarketResult.Found(MarketMix(first, more = "t1"))
        startMix()
        at(first, 0)
        // The owner takes the mix's last song out and puts two of their own among its songs: three
        // of its songs are left after the one playing, so nothing is asked yet, and the mix goes on.
        val mine = listOf(song("phone", "1"), song("phone", "2"))
        val edited = first.take(2) + mine + first.subList(2, 4)
        at(edited, 0)
        assertEquals(listOf("artist Air"), catalogue.asked)
        // Two of its own left, though four songs follow: more is asked for.
        catalogue.more += MarketResult.Found(MarketMix(mixSongs("f"), more = "t2"))
        at(edited, 1)
        assertEquals(listOf(listOf("f")), appended.map { list -> list.map { it.id.key } })
    }

    @Test
    fun aPieceOfOnlyQueuedSongsIsSkippedAtOnceButNotForever() = runBlocking {
        val first = mixSongs("a", "b")
        catalogue.first = MarketResult.Found(MarketMix(first, more = "t1"))
        startMix()
        catalogue.more += MarketResult.Found(MarketMix(mixSongs("a", "b"), more = "t2"))
        catalogue.more += MarketResult.Found(MarketMix(mixSongs("c"), more = "t3"))
        at(first, 1)
        assertEquals(listOf("artist Air", "more t1", "more t2"), catalogue.asked)
        assertEquals(listOf(listOf("c")), appended.map { list -> list.map { it.id.key } })
        // A catalogue that keeps handing back the same token ends the mix rather than loop.
        val longer = first + appended.single()
        catalogue.more += MarketResult.Found(MarketMix(mixSongs("a"), more = "t3"))
        at(longer, 2)
        at(longer, 2)
        assertEquals(listOf("artist Air", "more t1", "more t2", "more t3"), catalogue.asked)
    }

    @Test
    fun aTokenHandedBackAgainEndsTheMixEvenAfterAnother() = runBlocking {
        val first = mixSongs("a", "b")
        catalogue.first = MarketResult.Found(MarketMix(first, more = "t1"))
        startMix()
        catalogue.more += MarketResult.Found(MarketMix(mixSongs("a"), more = "t2"))
        catalogue.more += MarketResult.Found(MarketMix(mixSongs("b"), more = "t1"))
        at(first, 1)
        at(first, 1)
        assertEquals(listOf("artist Air", "more t1", "more t2"), catalogue.asked)
        assertTrue(appended.isEmpty())
    }

    @Test
    fun whatTheOwnerPlaysIsTheirsEvenWhenItHoldsTheMixsSongs() = runBlocking {
        val first = mixSongs("a", "b", "c", "d", "e")
        catalogue.first = MarketResult.Found(MarketMix(first, more = "t1"))
        startMix()
        at(first, 0)
        // An album from the same catalogue that shares the mix's last song, played near its end.
        val album = listOf(song(Catalogue.ID, "x"), song(Catalogue.ID, "y"), song(Catalogue.ID, "e"))
        ownerPlays(album)
        catalogue.more += MarketResult.Found(MarketMix(mixSongs("f"), more = "t2"))
        at(album, 1)
        at(album, 2)
        assertEquals(listOf("artist Air"), catalogue.asked)
        assertTrue(appended.isEmpty())
    }

    @Test
    fun aMixThePlayerDidNotQueueIsNotKeptGoing() = runBlocking {
        val first = mixSongs("a", "b")
        catalogue.first = MarketResult.Found(MarketMix(first, more = "t1"))
        // The player was handed the songs but replaced nothing.
        mixes.play(mixes.start(MixSeed.Artist("Air")) as MixStart.Started) {}
        // Later the owner adds the same songs to what is queued.
        at(first, 1)
        assertEquals(listOf("artist Air"), catalogue.asked)
    }

    @Test
    fun aCatalogueOutOfReachIsAskedOnceMoreLaterThenWaitsForTheNextSong() = runBlocking {
        val first = mixSongs("a", "b", "c")
        catalogue.first = MarketResult.Found(MarketMix(first, more = "t1"))
        startMix()
        queue.value = first
        catalogue.more += MarketResult.Refused(MarketTrouble.Unreachable)
        catalogue.more += MarketResult.Refused(MarketTrouble.Unreachable)
        // Out of reach: asks to be tried once more a while later.
        assertTrue(mixes.topUp(2))
        // That try fails too: no further later try, only the next change.
        assertFalse(mixes.topUp(2))
        catalogue.more += MarketResult.Found(MarketMix(mixSongs("d"), more = "t2"))
        assertFalse(mixes.topUp(2))
        assertEquals(listOf(listOf("d")), appended.map { list -> list.map { it.id.key } })
        assertEquals(listOf("artist Air", "more t1", "more t1", "more t1"), catalogue.asked)
    }

    @Test
    fun moreIsWantedOnceFewerThanThreeAreLeft() {
        assertTrue(!mixWantsMore(left = 3))
        assertTrue(mixWantsMore(left = 2))
        assertTrue(mixWantsMore(left = 0))
    }
}
