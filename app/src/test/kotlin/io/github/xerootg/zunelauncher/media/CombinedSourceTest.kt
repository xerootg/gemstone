package io.github.xerootg.zunelauncher.media

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CombinedSourceTest {
    /** A source of a few named tracks, all in one album. */
    private class Fake(
        override val name: String,
        titles: List<String>,
        trouble: SourceTrouble? = null,
        override val shelves: Set<Shelf> = setOf(Shelf.Music),
        private val films: List<String> = emptyList(),
    ) : MediaSource {
        val tracks = titles.map {
            val id = MediaId(name, MediaId.Kind.Track, it)
            Track(id, it, "artist", null, "album", MediaId(name, MediaId.Kind.Album, "1"), null, null, 0, null, LateAddress.media(id))
        }
        var streamed: MediaId? = null
        override val access = MutableStateFlow(SourceAccess(audio = trouble == null, video = false, trouble = trouble))
        override val revision = MutableStateFlow(0)
        override suspend fun artists() = listOf(Artist(MediaId(name, MediaId.Kind.Artist, "1"), "$name artist", 1, tracks.size))
        override suspend fun albums(within: MediaId, limit: Int) = emptyList<Album>()
        override suspend fun albumPage(from: Int, count: Int) = emptyList<Album>()
        override suspend fun tracks(within: MediaId) = if (within.source == name) tracks else emptyList()
        override suspend fun trackPage(from: Int, count: Int) = LocalLibrary.pageOf(tracks, from, count)
        override suspend fun genres() = emptyList<Genre>()
        override suspend fun videoPage(shelf: Shelf, from: Int, count: Int) =
            if (shelf != Shelf.Films) emptyList() else LocalLibrary.pageOf(films.map { Video(MediaId(name, MediaId.Kind.Video, it), it, 0, null, "", Shelf.Films) }, from, count)
        override suspend fun stream(id: MediaId): Stream? {
            streamed = id
            return Stream("https://example.org/$id")
        }
    }

    private suspend fun settle(check: () -> Boolean) = withTimeout(5_000) { while (!check()) delay(10) }

    @Test
    fun mergesListsAndRoutesByTheIdsSource() = runBlocking {
        val phone = Fake("local", listOf("b", "d"))
        val server = Fake("subsonic-1", listOf("a", "c"))
        val combined = CombinedSource(MutableStateFlow(listOf(LabelledSource(phone, "this phone"), LabelledSource(server, "navidrome"))))
        settle { combined.withMusic.value.size == 2 }
        assertEquals(listOf("a", "b", "c", "d"), combined.trackPage(0, 10).map { it.title })
        assertEquals(listOf("a", "c"), combined.tracks(MediaId("subsonic-1", MediaId.Kind.Album, "1")).map { it.title })
        val id = server.tracks[0].id
        combined.stream(id)
        assertEquals(id, server.streamed)
        assertNull(phone.streamed)
        assertEquals("navidrome", combined.labelOf(id))
        assertEquals(listOf("local artist", "subsonic-1 artist"), combined.artists().map { it.name })
    }

    @Test
    fun labelsOnlyWhenTwoSourcesHaveMusicAndTroublesAreNamed() = runBlocking {
        val phone = Fake("local", listOf("b"))
        val server = Fake("subsonic-1", emptyList(), trouble = SourceTrouble.Unreachable)
        val combined = CombinedSource(MutableStateFlow(listOf(LabelledSource(phone, "this phone"), LabelledSource(server, "navidrome"))))
        settle { combined.troubles.value.isNotEmpty() && combined.withMusic.value.isNotEmpty() }
        assertNull(combined.labelOf(phone.tracks[0].id))
        assertEquals(listOf(SourceProblem("navidrome", SourceTrouble.Unreachable, setOf(Shelf.Music), "subsonic-1")), combined.troubles.value)
    }

    @Test
    fun filmsMergeInNameOrderAndShelvesAreGathered() = runBlocking {
        val phone = Fake("local", emptyList(), shelves = setOf(Shelf.Music, Shelf.Clips))
        val server = Fake("jellyfin-1", emptyList(), shelves = setOf(Shelf.Films, Shelf.Television), films = listOf("Alien", "Heat"))
        val other = Fake("jellyfin-2", emptyList(), shelves = setOf(Shelf.Films), films = listOf("Brazil"))
        val combined = CombinedSource(MutableStateFlow(listOf(LabelledSource(phone, "this phone"), LabelledSource(server, "a"), LabelledSource(other, "b"))))
        settle { Shelf.Television in combined.offered.value && combined.revision.value > 0 }
        assertEquals(setOf(Shelf.Music, Shelf.Clips, Shelf.Films, Shelf.Television), combined.offered.value)
        assertEquals(listOf("Alien", "Brazil", "Heat"), combined.videoPage(Shelf.Films, 0, 10).map { it.title })
        assertEquals(emptyList<Video>(), combined.videoPage(Shelf.Clips, 0, 10))
    }
}
