package io.github.xerootg.zunelauncher.sources.jellyfin

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyfinProfileTest {
    private val profile = JellyfinProfile.of(
        mapOf("hevc" to VideoLimit(1920, 1080, tenBit = true), "h264" to VideoLimit(3840, 2160, tenBit = false)),
        setOf("aac"),
    )

    private fun codec(name: String): JsonObject =
        profile["CodecProfiles"]!!.jsonArray.map { it.jsonObject }.single { it["Codec"]!!.jsonPrimitive.content == name }

    // Each condition as "Property Condition Value".
    private fun conditions(name: String) = codec(name)["Conditions"]!!.jsonArray.map {
        val c = it.jsonObject
        listOf("Property", "Condition", "Value").joinToString(" ") { key -> c[key]!!.jsonPrimitive.content }
    }

    @Test
    fun eachCodecCarriesItsDecodersLargestPicture() {
        assertTrue("Width LessThanEqual 1920" in conditions("hevc"))
        assertTrue("Height LessThanEqual 1080" in conditions("hevc"))
        assertTrue("Width LessThanEqual 3840" in conditions("h264"))
        assertTrue("Height LessThanEqual 2160" in conditions("h264"))
        assertEquals("Video", codec("h264")["Type"]!!.jsonPrimitive.content)
    }

    @Test
    fun tenBitFilesPlayDirectlyOnlyWhereTheDecoderTakesThem() {
        assertTrue("VideoBitDepth LessThanEqual 10" in conditions("hevc"))
        assertTrue("VideoBitDepth LessThanEqual 8" in conditions("h264"))
    }

    @Test
    fun aFigureTheServerDoesNotKnowDoesNotForceATranscode() {
        codec("h264")["Conditions"]!!.jsonArray.forEach { assertEquals("false", it.jsonObject["IsRequired"]!!.jsonPrimitive.content) }
    }

    @Test
    fun directPlayNamesEveryCodecWithALimit() {
        val direct = profile["DirectPlayProfiles"]!!.jsonArray.single().jsonObject
        assertEquals("h264,hevc", direct["VideoCodec"]!!.jsonPrimitive.content)
    }
}
