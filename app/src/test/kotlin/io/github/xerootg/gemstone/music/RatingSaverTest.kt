package io.github.xerootg.gemstone.music

import io.github.xerootg.gemstone.media.Album
import io.github.xerootg.gemstone.media.Artist
import io.github.xerootg.gemstone.media.Genre
import io.github.xerootg.gemstone.media.MediaId
import io.github.xerootg.gemstone.media.MediaSource
import io.github.xerootg.gemstone.media.Rating
import io.github.xerootg.gemstone.media.Ratings
import io.github.xerootg.gemstone.media.Shelf
import io.github.xerootg.gemstone.media.SourceAccess
import io.github.xerootg.gemstone.media.SourceTrouble
import io.github.xerootg.gemstone.media.Track
import io.github.xerootg.gemstone.backup.MapBlobs
import io.github.xerootg.gemstone.net.WaitingWrites
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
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

    @Test
    fun aRatingOfflineWaitsOnThePhoneStillShownAndIsSentOnceWhenBack() = runBlocking {
        val source = Slow()
        val blobs = MapBlobs()
        val waiting = WaitingWrites(blobs, "ratings.json", Rating.serializer())
        val saver = RatingSaver(source, this, holdMs = 200, settleMs = 0, waiting = waiting, io = Dispatchers.Unconfined)
        var told: SourceTrouble? = null
        saver.set(song, Rating.Liked) { told = it }
        source.asked.single().second.complete(SourceTrouble.Offline)
        settle()
        // Not undone, and not reported as lost: it waits, and the line says it will go.
        assertEquals(Rating.Liked, saver.shown(song, source.ratings.value))
        assertEquals(waitingLine(SourceTrouble.Offline), saver.notice.value?.line)
        assertNull(told)
        assertEquals(mapOf(song.encoded to Rating.Liked), waiting.all())

        // The app closed and opened again: it still shows.
        val again = RatingSaver(source, this, holdMs = 200, settleMs = 0, waiting = waiting, io = Dispatchers.Unconfined)
        settle()
        assertEquals(Rating.Liked, again.shown(song, source.ratings.value))

        again.sendWaiting()
        settle()
        assertEquals(2, source.asked.size)
        assertEquals(Rating.Liked, source.asked[1].first)
        source.asked[1].second.complete(null)
        settle()
        assertEquals(emptyMap<String, Rating>(), waiting.all())
        assertEquals(emptyMap<MediaId, Rating>(), again.pending.value)
        // Sent once: nothing is left to send again.
        again.sendWaiting()
        settle()
        assertEquals(2, source.asked.size)
    }

    @Test
    fun aRatingWaitingIsLetGoWhenTheServerTurnsItDownOnceBack() = runBlocking {
        val source = Slow()
        val waiting = WaitingWrites(MapBlobs(), "ratings.json", Rating.serializer())
        val saver = RatingSaver(source, this, holdMs = 200, settleMs = 0, waiting = waiting, io = Dispatchers.Unconfined)
        saver.set(song, Rating.Liked)
        source.asked.single().second.complete(SourceTrouble.Unreachable)
        settle()
        saver.sendWaiting()
        settle()
        source.asked[1].second.complete(SourceTrouble.SignedOut)
        settle()
        assertEquals(Rating.Neutral, saver.shown(song, source.ratings.value))
        assertEquals(notSavedLine(SourceTrouble.SignedOut), saver.notice.value?.line)
        assertEquals(emptyMap<String, Rating>(), waiting.all())
    }

    @Test
    fun aNewerRatingSetWhileOneWaitsReplacesIt() = runBlocking {
        val source = Slow()
        val waiting = WaitingWrites(MapBlobs(), "ratings.json", Rating.serializer())
        val saver = RatingSaver(source, this, holdMs = 200, settleMs = 0, waiting = waiting, io = Dispatchers.Unconfined)
        saver.set(song, Rating.Liked)
        source.asked.single().second.complete(SourceTrouble.Offline)
        settle()
        saver.set(song, Rating.Disliked)
        source.asked[1].second.complete(null)
        settle()
        // The newer one saved: the older one waiting is gone and is never sent.
        assertEquals(emptyMap<String, Rating>(), waiting.all())
        saver.sendWaiting()
        settle()
        assertEquals(2, source.asked.size)
    }
}
