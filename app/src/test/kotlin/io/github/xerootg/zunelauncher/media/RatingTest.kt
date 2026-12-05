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
    fun aSongIsRatedByItsSourceWhereThatKeepsRatingsOtherwiseOnThePhone() {
        val song = MediaId("ytmusic", MediaId.Kind.Track, "dQw4w9WgXcQ")
        assertEquals(RatingKeeper.Source, ratingKeeper(song, null))
        assertEquals(RatingKeeper.Source, ratingKeeper(song, Unratable.SignedOut))
        assertEquals(RatingKeeper.Phone, ratingKeeper(song, Unratable.KeepsNone))
        assertEquals(RatingKeeper.None, ratingKeeper(MediaId("jellyfin-1", MediaId.Kind.Video, "v"), Unratable.NotASong))
        assertEquals(RatingKeeper.None, ratingKeeper(MediaId("local", MediaId.Kind.Album, "1"), null))
    }

    @Test
    fun aCatalogueSongsRatingIsFoundAgainByItsIdNextTime() = runBlocking {
        // The catalogue's id for a song is its video id, the same in every answer and every session.
        val song = MediaId("ytmusic", MediaId.Kind.Track, "dQw4w9WgXcQ")
        val file = MapFile()
        assertTrue(LocalRatings(file).rate(song, Rating.Disliked))
        val later = LocalRatings(file)
        later.load()
        assertEquals(Rating.Disliked, later.ratings.value[MediaId.decode(song.encoded)!!])
        assertEquals(Rating.Neutral, later.ratings.value[MediaId("ytmusic", MediaId.Kind.Track, "other")])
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
