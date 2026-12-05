package io.github.xerootg.zunelauncher.music

import io.github.xerootg.zunelauncher.media.Album
import io.github.xerootg.zunelauncher.media.Artist
import io.github.xerootg.zunelauncher.media.Genre
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.MediaSource
import io.github.xerootg.zunelauncher.media.Rating
import io.github.xerootg.zunelauncher.media.Ratings
import io.github.xerootg.zunelauncher.media.Shelf
import io.github.xerootg.zunelauncher.media.SourceAccess
import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.media.Track
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RatingSaverTest {
    /** A source whose saves each wait for the test to answer them, in the order they were asked. */
    private class Slow : MediaSource {
        val asked = ArrayList<Pair<Rating, CompletableDeferred<SourceTrouble?>>>()
        val held = HashMap<MediaId, Rating>()
        override val name = "local"
        override val shelves = setOf(Shelf.Music)
        override val access = MutableStateFlow(SourceAccess(audio = true, video = false))
        override val revision = MutableStateFlow(0)
        override val ratings = MutableStateFlow(Ratings.None)
        override suspend fun artists() = emptyList<Artist>()
        override suspend fun albums(within: MediaId, limit: Int) = emptyList<Album>()
        override suspend fun albumPage(from: Int, count: Int) = emptyList<Album>()
        override suspend fun tracks(within: MediaId) = emptyList<Track>()
        override suspend fun trackPage(from: Int, count: Int) = emptyList<Track>()
        override suspend fun genres() = emptyList<Genre>()
        override fun unratable(id: MediaId) = null
        override suspend fun rate(id: MediaId, rating: Rating): SourceTrouble? {
            val answer = CompletableDeferred<SourceTrouble?>()
            asked += rating to answer
            return answer.await().also {
                if (it == null) {
                    held[id] = rating
                    val now = HashMap(held)
                    ratings.value = Ratings { key -> now[key] ?: Rating.Neutral }
                }
            }
        }
    }

    private val song = MediaId("local", MediaId.Kind.Track, "1")

    // Lets every coroutine woken by an answer run as far as it can.
    private suspend fun settle() = repeat(10) { yield() }

    @Test
    fun aFailedSaveReturnsTheHeartAndSaysWhy() = runBlocking {
        val source = Slow()
        val saver = RatingSaver(source, this, holdMs = 200, settleMs = 0)
        var told: SourceTrouble? = null
        saver.set(song, Rating.Liked) { told = it }
        // Shown at once, before the source answers.
        assertEquals(Rating.Liked, saver.shown(song, source.ratings.value))
        source.asked.single().second.complete(SourceTrouble.Unreachable)
        settle()
        assertEquals(Rating.Neutral, saver.shown(song, source.ratings.value))
        assertEquals(notSavedLine(SourceTrouble.Unreachable), saver.notice.value?.line)
        assertEquals(SourceTrouble.Unreachable, told)
    }

    @Test
    fun twoQuickTapsAreSavedInTurnAndOnlyTheLastSaysHowItWent() = runBlocking {
        val source = Slow()
        val saver = RatingSaver(source, this, holdMs = 200, settleMs = 0)
        var told: SourceTrouble? = null
        saver.set(song, Rating.Liked) { told = it }
        saver.set(song, Rating.Disliked) { told = it }
        assertEquals(Rating.Disliked, saver.shown(song, source.ratings.value))
        // The second waits for the first.
        assertEquals(listOf(Rating.Liked), source.asked.map { it.first })
        source.asked[0].second.complete(SourceTrouble.Failed)
        settle()
        // The first failing says nothing while the second is still to come.
        assertNull(saver.notice.value)
        assertEquals(Rating.Disliked, saver.shown(song, source.ratings.value))
        assertEquals(listOf(Rating.Liked, Rating.Disliked), source.asked.map { it.first })
        source.asked[1].second.complete(null)
        settle()
        assertNull(saver.notice.value)
        assertNull(told)
        assertEquals(Rating.Disliked, saver.shown(song, source.ratings.value))
        assertEquals(emptyMap<MediaId, Rating>(), saver.pending.value)
    }

    @Test
    fun aRatingSteppedPastWhileSettlingIsNeverSaved() = runBlocking {
        val source = Slow()
        val saver = RatingSaver(source, this, holdMs = 200, settleMs = 100)
        saver.set(song, Rating.Liked)
        saver.set(song, Rating.Disliked)
        while (source.asked.isEmpty()) delay(10)
        assertEquals(listOf(Rating.Disliked), source.asked.map { it.first })
        source.asked.single().second.complete(null)
        settle()
        assertEquals(Rating.Disliked, saver.shown(song, source.ratings.value))
        assertEquals(emptyMap<MediaId, Rating>(), saver.pending.value)
    }

    @Test
    fun aSlowSourceDoesNotHoldUpAnotherSourcesRating() = runBlocking {
        val source = Slow()
        val saver = RatingSaver(source, this, holdMs = 200, settleMs = 0)
        val serverSong = MediaId("subsonic-1", MediaId.Kind.Track, "9")
        saver.set(serverSong, Rating.Liked)
        saver.set(song, Rating.Liked)
        settle()
        // Both are asked while the server's is still unanswered.
        assertEquals(2, source.asked.size)
        source.asked[1].second.complete(null)
        settle()
        assertEquals(Rating.Liked, source.ratings.value[song])
        assertEquals(mapOf(serverSong to Rating.Liked), saver.pending.value)
        source.asked[0].second.complete(null)
        settle()
        assertEquals(emptyMap<MediaId, Rating>(), saver.pending.value)
    }
}
