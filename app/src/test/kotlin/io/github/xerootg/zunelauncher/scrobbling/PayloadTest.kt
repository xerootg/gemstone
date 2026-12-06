package io.github.xerootg.zunelauncher.scrobbling

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class PayloadTest {
    private fun json(text: String) = Json.parseToJsonElement(text)

    @Test
    fun aSingleListenInTheApiFormat() {
        val body = ListenBrainzClient.payload(
            ListenBrainzClient.SINGLE,
            listOf(Listen("Track", "Artist", "Album", 222_000, 1_700_000_000)),
            testClient,
        )
        val expected = """
            {"listen_type":"single","payload":[{"listened_at":1700000000,"track_metadata":{
              "artist_name":"Artist","track_name":"Track","release_name":"Album",
              "additional_info":{"duration_ms":222000,"media_player":"Zune Launcher",
                "submission_client":"Zune Launcher","submission_client_version":"1.2"}}}]}
        """
        assertEquals(json(expected), body)
    }

    @Test
    fun whatIsNotKnownIsLeftOut() {
        val body = ListenBrainzClient.payload(ListenBrainzClient.IMPORT, listOf(listen(1), listen(2)), testClient)
        val expected = """
            {"listen_type":"import","payload":[
              {"listened_at":1700000001,"track_metadata":{"artist_name":"artist","track_name":"song 1",
                "additional_info":{"media_player":"Zune Launcher","submission_client":"Zune Launcher","submission_client_version":"1.2"}}},
              {"listened_at":1700000002,"track_metadata":{"artist_name":"artist","track_name":"song 2",
                "additional_info":{"media_player":"Zune Launcher","submission_client":"Zune Launcher","submission_client_version":"1.2"}}}]}
        """
        assertEquals(json(expected), body)
    }

    @Test
    fun playingNowCarriesNoTime() {
        val body = ListenBrainzClient.payload(ListenBrainzClient.PLAYING_NOW, listOf(listen(1)), testClient)
        assertEquals(null, (body["payload"] as kotlinx.serialization.json.JsonArray)[0].let { (it as kotlinx.serialization.json.JsonObject)["listened_at"] })
    }

    @Test
    fun anItemNeedsANameAndAnArtist() {
        assertEquals(null, song(track = " ").listen(0))
        assertEquals(null, PlayedItem("local", Reported.Music, "song", "", null, 0).listen(0))
        // Seconds, and an unknown length and empty album left out.
        assertEquals(Listen("song", "artist", null, null, 1_700_000_000), PlayedItem("local", Reported.Music, " song ", "artist", "", 0).listen(1_700_000_000_999))
    }

    @Test
    fun aNameThatStandsInForAMissingOneIsNoName() {
        // The library's word for an untagged artist, and what servers say instead.
        assertEquals(null, PlayedItem("local", Reported.Music, "song", "unknown", "album", 0).listen(0))
        assertEquals(null, PlayedItem("subsonic-1", Reported.Music, "song", "[Unknown Artist]", "album", 0).listen(0))
        assertEquals(null, PlayedItem("local", Reported.Music, "Unknown", "artist", "album", 0).listen(0))
        // As the album it is left out, and the listen still goes.
        assertEquals(Listen("song", "artist", null, null, 0), PlayedItem("local", Reported.Music, "song", "artist", "unknown", 0).listen(0))
        assertEquals(Listen("song", "artist", null, null, 0), PlayedItem("jellyfin-1", Reported.Music, "song", "artist", "[Unknown Artist]", 0).listen(0))
    }
}
