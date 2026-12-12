package io.github.xerootg.gemstone.offline

import io.github.xerootg.gemstone.media.LateAddress
import io.github.xerootg.gemstone.media.MediaId
import io.github.xerootg.gemstone.media.Playable
import io.github.xerootg.gemstone.media.Track
import io.github.xerootg.gemstone.sources.feeds.Blobs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeptBookTest {
    private fun item(key: String, source: String = "subsonic-1") = KeptItem(MediaId(source, MediaId.Kind.Track, key).encoded, "song $key", "artist")

    private val a = item("a")
    private val b = item("b")
    private val c = item("c")
    private val album = KeptGroup("subsonic-1:album:al", "album", "artist")

    @Test
    fun aSongKeptFromTheQueueKeepsItsLinks() {
        // A song read back from the player is a plain playable, not a Track, but carries its links.
        val artist = MediaId("subsonic-1", MediaId.Kind.Artist, "ar")
        val album = MediaId("subsonic-1", MediaId.Kind.Album, "al")
        val queued = object : Playable {
            override val id = MediaId("subsonic-1", MediaId.Kind.Track, "q")
            override val title = "song"
            override val subtitle = "artist"
            override val artwork: String? = null
            override val uri = ""
            override val durationMs = 0L
            override val artistId = artist
            override val albumId = album
        }
        val kept = KeptItem.of(queued)
        assertEquals(artist.encoded, kept.artistId)
        assertEquals(album.encoded, kept.albumId)
    }

    @Test
    fun keepingAloneAndAsAGroup() {
        val book = KeptBook().keep(listOf(a)).keep(listOf(b, c), album)
        assertTrue(book.isKept(a.id) && book.isKept(b.id) && book.isKept(c.id))
        assertEquals(setOf(a.id), book.alone)
        assertEquals(listOf(b.id, c.id), book.groups[album.key]?.members)
    }

    @Test
    fun removingAGroupKeepsWhatIsKeptForAnotherReason() {
        val book = KeptBook().keep(listOf(b)).keep(listOf(b, c), album)
        val (left, gone) = book.remove(album.key)
        assertEquals(setOf(c.id), gone)
        assertTrue(left.isKept(b.id))
        assertFalse(left.isKept(c.id))
        assertNull(left.groups[album.key])
    }

    @Test
    fun removingAnItemTakesItOutOfItsGroupsAndLeavesTheRest() {
        val book = KeptBook().keep(listOf(a, b), album)
        val (left, gone) = book.remove(a.id)
        assertEquals(setOf(a.id), gone)
        assertEquals(listOf(b.id), left.groups[album.key]?.members)
        // The last member gone, the group goes too.
        val (empty, alsoGone) = left.remove(b.id)
        assertEquals(setOf(b.id), alsoGone)
        assertTrue(empty.groups.isEmpty() && empty.items.isEmpty())
    }

    @Test
    fun removingWhatIsNotKeptChangesNothing() {
        val book = KeptBook().keep(listOf(a))
        assertEquals(book to emptySet<String>(), book.remove("nothing"))
    }

    @Test
    fun keepingAgainClearsAFailureAndAGroupKeptAgainKeepsItsMembers() {
        val failed = KeptBook().keep(listOf(a, b), album).failed(a.id, "the server cannot be reached")
        assertEquals("the server cannot be reached", failed.items[a.id]?.failure)
        val again = failed.keep(listOf(a, c), album)
        assertNull(again.items[a.id]?.failure)
        assertEquals(listOf(a.id, c.id, b.id), again.groups[album.key]?.members)
    }

    @Test
    fun anAccountRemovedTakesAllItsItems() {
        val other = item("x", source = "audiobookshelf-2")
        val book = KeptBook().keep(listOf(a, other)).keep(listOf(b), album)
        val (left, gone) = book.removeSource("subsonic-1")
        assertEquals(setOf(a.id, b.id), gone)
        assertEquals(setOf(other.id), left.items.keys)
        assertTrue(left.groups.isEmpty())
    }

    @Test
    fun aKeptItemComesBackAsItsKindOfPlayable() {
        val id = MediaId("subsonic-1", MediaId.Kind.Track, "a")
        val track = Track(id, "song", "artist", MediaId("subsonic-1", MediaId.Kind.Artist, "ar"), "album", MediaId("subsonic-1", MediaId.Kind.Album, "al"), 1, 2, 1000, "zuneart:x", LateAddress.media(id))
        val back = KeptItem.of(track).playable() as Track
        assertEquals(track.copy(disc = null, trackNumber = null), back)
    }

    @Test
    fun theStoreWritesEveryChangeAndReadsItBack() {
        val blobs = MapBlobs()
        val store = KeptStore(blobs)
        val gone = store.change { it.keep(listOf(a, b), album).remove(a.id) }
        assertEquals(setOf(a.id), gone)
        val again = KeptStore(blobs).also { it.load() }
        assertEquals(store.book.value, again.book.value)
        assertTrue(again.book.value.isKept(b.id))
    }

    @Test
    fun anUnreadableStoreStartsEmpty() {
        val blobs = MapBlobs().apply { write("kept.json", "{not json") }
        val store = KeptStore(blobs).also { it.load() }
        assertTrue(store.book.value.items.isEmpty())
    }

    private class MapBlobs : Blobs {
        private val map = HashMap<String, String>()

        override fun read(name: String) = map[name]

        override fun has(name: String) = name in map

        override fun write(name: String, text: String?) {
            if (text == null) map.remove(name) else map[name] = text
        }
    }
}
