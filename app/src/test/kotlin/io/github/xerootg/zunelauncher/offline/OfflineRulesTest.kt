package io.github.xerootg.zunelauncher.offline

import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.scheduler.Requirements
import io.github.xerootg.zunelauncher.media.LateAddress
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.Stream
import io.github.xerootg.zunelauncher.media.StreamPart
import io.github.xerootg.zunelauncher.media.StreamShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineRulesTest {
    private val song = MediaId("subsonic-ab12", MediaId.Kind.Track, "tr-77")
    private val book = MediaId("audiobookshelf-cd34", MediaId.Kind.Book, "li-9")

    @Test
    fun keysAreMadeFromTheMediaIdAlone() {
        val key = OfflineRules.keyOf(song)
        assertEquals(LateAddress.media(song), key)
        assertEquals(song, OfflineRules.itemOf(key))
        assertEquals(key, OfflineRules.keyFor(LateAddress.media(song)))
        // Made of the id alone, so it is the same for every copy of the id; that the address an
        // item is read from never becomes its key is tested against the store (OfflineStoreTest).
        assertEquals(key, OfflineRules.keyOf(MediaId(song.source, song.kind, song.key)))
    }

    @Test
    fun aKeptFileIsAskedForOnlyWhenItIsMissing() {
        assertTrue(OfflineRules.needsAsking(null, again = false, gone = false))
        assertTrue(OfflineRules.needsAsking(Download.STATE_REMOVING, again = false, gone = false))
        assertTrue(OfflineRules.needsAsking(Download.STATE_FAILED, again = true, gone = false))
        assertFalse(OfflineRules.needsAsking(Download.STATE_FAILED, again = false, gone = false))
        assertFalse(OfflineRules.needsAsking(Download.STATE_DOWNLOADING, again = true, gone = false))
        assertFalse(OfflineRules.needsAsking(Download.STATE_COMPLETED, again = true, gone = false))
        // Done in the index, but its file was let go while it was not kept.
        assertTrue(OfflineRules.needsAsking(Download.STATE_COMPLETED, again = false, gone = true))
    }

    @Test
    fun aRealAddressIsNeverAKey() {
        assertNull(OfflineRules.keyFor("https://music.example/rest/stream?id=tr-77&t=5f4dcc3b"))
        assertNull(OfflineRules.keyFor("content://media/external/audio/media/5"))
    }

    @Test
    fun theFirstFileSharesTheItemsKeyAndTheOthersHaveTheirOwn() {
        assertEquals(OfflineRules.keyOf(book), OfflineRules.keyFor(LateAddress.part(book, 0)))
        assertEquals(OfflineRules.keyOf(book, 2), OfflineRules.keyFor(LateAddress.part(book, 2)))
        assertEquals(book, OfflineRules.itemOf(OfflineRules.keyOf(book, 2)))
    }

    @Test
    fun onlyAudioIsCached() {
        assertTrue(OfflineRules.keepable(song))
        assertTrue(OfflineRules.keepable(book))
        assertTrue(OfflineRules.keepable(MediaId("feeds", MediaId.Kind.Episode, "a/b")))
        val film = MediaId("jellyfin-ef56", MediaId.Kind.Video, "v1")
        assertFalse(OfflineRules.keepable(film))
        assertNull(OfflineRules.keyFor(LateAddress.media(film)))
    }

    @Test
    fun downloadsWaitForAnUnmeteredNetworkUnlessMobileDataIsAllowed() {
        assertEquals(Requirements.NETWORK_UNMETERED, OfflineRules.requirementsFor(mobileData = false))
        assertEquals(Requirements.NETWORK, OfflineRules.requirementsFor(mobileData = true))
        // And the setting starts at not allowed.
        val settings = OfflineSettings(MemoryValues())
        assertFalse(settings.mobileData.value)
        assertEquals(Requirements.NETWORK_UNMETERED, OfflineRules.requirementsFor(settings.mobileData.value))
    }

    // The play decision with nothing dropped, for the cases where nothing should be.
    private fun play(stored: StreamShape?, complete: Boolean, sourceThere: Boolean = true, storedRevision: String? = null, ask: () -> Stream?): StreamShape? =
        OfflineRules.shapeToPlay(stored, storedRevision, complete, sourceThere, ask) { throw AssertionError("nothing should be dropped") }

    @Test
    fun aWhollyKeptItemPlaysFromTheDiskWithoutAskingItsSource() {
        val stored = StreamShape(null, listOf(60_000L, 50_000L))
        var asked = false
        val shape = play(stored, complete = true) { asked = true; null }
        assertEquals(stored, shape)
        assertFalse(asked)
    }

    @Test
    fun aPartlyKeptItemAsksItsSourceAndFallsBackOnWhatIsThere() {
        val stored = StreamShape(null, emptyList())
        val given = Stream("https://music.example/a", parts = listOf(StreamPart("https://music.example/1", 10), StreamPart("https://music.example/2", 20)))
        assertEquals(StreamShape(null, listOf(10L, 20L)), play(stored, complete = false) { given })
        // The source has no answer (the phone is offline): what is on the phone plays as far as it goes.
        assertEquals(stored, play(stored, complete = false) { null })
    }

    @Test
    fun anItemWhoseSourceIsGoneDoesNotPlayAtAll() {
        val stored = StreamShape(null, emptyList())
        var asked = false
        assertNull(play(stored, complete = true, sourceThere = false) { asked = true; null })
        assertNull(play(null, complete = false, sourceThere = false) { asked = true; null })
        assertFalse(asked)
    }

    @Test
    fun anotherCopyOfAPartlyCachedItemDropsWhatIsThereFirst() {
        val stored = StreamShape(null, emptyList())
        val other = Stream("https://cdn.example/b", revision = "251/4100000")
        var dropped = 0
        val shape = OfflineRules.shapeToPlay(stored, "140/3300000", complete = false, sourceThere = true, ask = { other }) { dropped++ }
        assertEquals(1, dropped)
        assertEquals(StreamShape(null, emptyList()), shape)
        // The same copy, or a source that names none, leaves what is there to be finished.
        assertEquals(stored, play(stored, complete = false, storedRevision = "140/3300000") { Stream("https://cdn.example/c", revision = "140/3300000") })
        assertEquals(stored, play(stored, complete = false, storedRevision = "140/3300000") { Stream("https://cdn.example/c") })
        assertEquals(stored, play(stored, complete = false, storedRevision = null) { other })
        // A whole copy is not asked about at all.
        assertEquals(stored, play(stored, complete = true, storedRevision = "140/3300000") { other })
    }

    @Test
    fun onlyTwoKnownRevisionsCanDiffer() {
        assertTrue(OfflineRules.changed("140/1", "251/2"))
        assertFalse(OfflineRules.changed("140/1", "140/1"))
        assertFalse(OfflineRules.changed(null, "251/2"))
        assertFalse(OfflineRules.changed("140/1", null))
    }

    @Test
    fun loadsOfAnItemWhoseSourceIsGoneAreRefusedEvenFromTheDisk() {
        val there = setOf("subsonic-ab12")
        val sourceThere = { id: MediaId -> id.source in there }
        assertEquals(OfflineRules.Route.Cache, OfflineRules.routeOf(LateAddress.media(song), sourceThere))
        val catalogueSong = MediaId("ytmusic", MediaId.Kind.Track, "dQw4w9WgXcQ")
        assertEquals(OfflineRules.Route.Refuse, OfflineRules.routeOf(LateAddress.media(catalogueSong), sourceThere))
        assertEquals(OfflineRules.Route.Refuse, OfflineRules.routeOf(LateAddress.part(book, 1), sourceThere))
        // Anything that is not an audio item's late address goes straight on, whatever is there.
        assertEquals(OfflineRules.Route.Direct, OfflineRules.routeOf("content://media/external/audio/media/5", sourceThere))
        assertEquals(OfflineRules.Route.Direct, OfflineRules.routeOf(LateAddress.media(MediaId("jellyfin-ef56", MediaId.Kind.Video, "v1")), sourceThere))
    }

    @Test
    fun completeMeansEveryFileToItsEnd() {
        val shape = StreamShape(null, listOf(1L, 2L, 3L))
        val cached = mutableSetOf(OfflineRules.keyOf(book, 0), OfflineRules.keyOf(book, 1))
        assertFalse(OfflineRules.complete(book, shape, cached::contains))
        cached += OfflineRules.keyOf(book, 2)
        assertTrue(OfflineRules.complete(book, shape, cached::contains))
        assertTrue(OfflineRules.complete(song, StreamShape(null, emptyList())) { it == OfflineRules.keyOf(song) })
    }

    private class Span(val key: String, val size: Long)

    @Test
    fun evictionNeverTouchesKeptItems() {
        val kept = setOf("kept-a", "kept-b")
        // Oldest first: the kept spans are the oldest of all, and much larger than the limit.
        val spans = listOf(Span("kept-a", 900), Span("kept-b", 900), Span("old", 100), Span("middle", 100), Span("new", 100))
        val drop = OfflineRules.toEvict(spans, Span::key, Span::size, kept::contains, limit = 150, incoming = 0)
        assertEquals(listOf("old", "middle"), drop.map { it.key })
        assertTrue(drop.none { it.key in kept })
        // Even with nothing allowed at all, only what is not kept goes.
        val all = OfflineRules.toEvict(spans, Span::key, Span::size, kept::contains, limit = 0, incoming = 1_000)
        assertEquals(listOf("old", "middle", "new"), all.map { it.key })
    }

    @Test
    fun keptItemsDoNotCountTowardTheLimit() {
        val spans = listOf(Span("kept", 10_000), Span("played", 100))
        assertTrue(OfflineRules.toEvict(spans, Span::key, Span::size, { it == "kept" }, limit = 100, incoming = 0).isEmpty())
        assertEquals(listOf("played"), OfflineRules.toEvict(spans, Span::key, Span::size, { it == "kept" }, limit = 100, incoming = 1).map { it.key })
    }

    @Test
    fun partsLengthsRoundTrip() {
        assertEquals(listOf(1L, 22L, 333L), OfflineRules.decodeParts(OfflineRules.encodeParts(listOf(1L, 22L, 333L))))
        assertEquals(emptyList<Long>(), OfflineRules.decodeParts(OfflineRules.encodeParts(emptyList())))
        assertNull(OfflineRules.decodeParts("1,x"))
        assertNull(OfflineRules.decodeParts("-4"))
    }

    @Test
    fun sizesInPlainWords() {
        assertEquals("nothing", OfflineRules.sizeWords(0))
        assertEquals("under 1 mb", OfflineRules.sizeWords(10_000))
        assertEquals("340 mb", OfflineRules.sizeWords(340L * 1024 * 1024))
        assertEquals("2 gb", OfflineRules.sizeWords(OfflineRules.DEFAULT_CACHE))
        assertEquals("1.5 gb", OfflineRules.sizeWords(1536L * 1024 * 1024))
        assertEquals(listOf("500 mb", "1 gb", "2 gb", "5 gb", "10 gb"), OfflineRules.CacheSizes.map(OfflineRules::sizeWords))
    }

    @Test
    fun theStorageFactsAreAFewWordsEach() {
        val mb = 1024L * 1024
        assertEquals(listOf("1.5 gb kept", "340 mb cached", "12 gb free"), OfflineRules.factLines(OfflineUsage(340 * mb, 1536 * mb, 12 * 1024 * mb)))
        assertEquals(listOf("nothing kept", "under 1 mb cached", "nothing free"), OfflineRules.factLines(OfflineUsage(10, 0, 0)))
        // The longest any can be stays short enough for one large line.
        val longest = listOf(0L, 10L, 999 * mb, 10_239 * mb).flatMap { OfflineRules.factLines(OfflineUsage(it, it, it)) }.maxOf { it.length }
        assertTrue(longest <= 17)
    }

    @Test
    fun theCacheSizeStartsAtTwoGigabytesAndIgnoresStrayValues() {
        assertEquals(OfflineRules.DEFAULT_CACHE, OfflineSettings(MemoryValues()).cacheBytes.value)
        assertEquals(OfflineRules.DEFAULT_CACHE, OfflineSettings(MemoryValues(mutableMapOf("cacheBytes" to "12345"))).cacheBytes.value)
        val values = MemoryValues()
        OfflineSettings(values).chooseCacheBytes(OfflineRules.CacheSizes.first())
        assertEquals(OfflineRules.CacheSizes.first(), OfflineSettings(values).cacheBytes.value)
    }
}
