package io.github.xerootg.zunelauncher.media

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RatingTest {
    @Test
    fun aTapStepsNeutralLikedDislikedAndRound() {
        assertEquals(Rating.Liked, Rating.Neutral.next())
        assertEquals(Rating.Disliked, Rating.Liked.next())
        assertEquals(Rating.Neutral, Rating.Disliked.next())
    }

    private class MapFile(val map: MutableMap<String, String> = HashMap()) : RatingFile {
        var writable = true

        override fun readAll(): Map<String, String> = HashMap(map)

        override fun write(key: String, value: String?): Boolean {
            if (!writable) return false
            if (value == null) map.remove(key) else map[key] = value
            return true
        }
    }

    private val song = MediaId("local", MediaId.Kind.Track, "42")
    private val other = MediaId("local", MediaId.Kind.Track, "7")

    @Test
    fun localRatingsAreKeptByMediaIdAndNeutralLeavesNoEntry() = runBlocking {
        val file = MapFile()
        val ratings = LocalRatings(file)
        ratings.rate(song, Rating.Liked)
        assertEquals(Rating.Liked, ratings.ratings.value[song])
        assertEquals(Rating.Neutral, ratings.ratings.value[other])
        assertEquals(mapOf("local:track:42" to "Liked"), file.map)
        ratings.rate(song, Rating.Disliked)
        assertEquals(Rating.Disliked, ratings.ratings.value[song])
        ratings.rate(song, Rating.Neutral)
        assertEquals(Rating.Neutral, ratings.ratings.value[song])
        assertEquals(emptyMap<String, String>(), file.map)
    }

    @Test
    fun localRatingsAreReadBackAndUnknownValuesIgnored() = runBlocking {
        val file = MapFile(mutableMapOf("local:track:42" to "Disliked", "local:track:7" to "Sideways"))
        val ratings = LocalRatings(file)
        assertEquals(Rating.Neutral, ratings.ratings.value[song])
        ratings.load()
        assertEquals(Rating.Disliked, ratings.ratings.value[song])
        assertEquals(Rating.Neutral, ratings.ratings.value[other])
        // Rating before any load still keeps what the file held.
        val fresh = LocalRatings(file)
        fresh.rate(other, Rating.Liked)
        assertEquals(Rating.Disliked, fresh.ratings.value[song])
        assertEquals(Rating.Liked, fresh.ratings.value[other])
    }

    @Test
    fun aRatingThatCannotBeWrittenIsNotShown() = runBlocking {
        val file = MapFile()
        val ratings = LocalRatings(file)
        assertTrue(ratings.rate(song, Rating.Liked))
        file.writable = false
        assertFalse(ratings.rate(song, Rating.Disliked))
        assertEquals(Rating.Liked, ratings.ratings.value[song])
        assertEquals(mapOf("local:track:42" to "Liked"), file.map)
    }
}
