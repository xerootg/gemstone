package io.github.xerootg.zunelauncher.sources.jellyfin

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * What this phone can play straight from a file, in the words of Jellyfin's device profile, so
 * the server sends the file itself when it can and transcodes only when it must. The codecs come
 * from the phone's own decoders (see [PhoneCodecs]); the containers are those the player reads.
 * A codec's name is not enough: each also carries the largest picture and the bit depth the
 * phone's decoder takes, so a file over them is transcoded instead of failing in the decoder.
 * The fallback is the server's adaptive stream of H.264 video and AAC sound in stereo, which
 * every Android phone decodes.
 */
internal object JellyfinProfile {
    /** Containers the player reads, by Jellyfin's names for them. */
    const val CONTAINERS = "mp4,m4v,mov,mkv,webm"

    /** The most the server is asked to send: high enough that a home network never forces a transcode. */
    const val MAX_BITRATE = 120_000_000

    fun of(video: Map<String, VideoLimit>, audio: Set<String>): JsonObject = buildJsonObject {
        put("Name", JellyfinClientInfo.CLIENT)
        put("MaxStreamingBitrate", MAX_BITRATE)
        put("MaxStaticBitrate", MAX_BITRATE)
        put(
            "DirectPlayProfiles",
            buildJsonArray {
                if (video.isNotEmpty() && audio.isNotEmpty()) {
                    add(
                        buildJsonObject {
                            put("Type", "Video")
                            put("Container", CONTAINERS)
                            put("VideoCodec", video.keys.sorted().joinToString(","))
                            put("AudioCodec", audio.sorted().joinToString(","))
                        },
                    )
                }
            },
        )
        put(
            "TranscodingProfiles",
            buildJsonArray {
                add(
                    buildJsonObject {
                        put("Type", "Video")
                        put("Container", "ts")
                        put("Protocol", "hls")
                        put("Context", "Streaming")
                        put("VideoCodec", "h264")
                        put("AudioCodec", "aac")
                        put("MaxAudioChannels", "2")
                        put("BreakOnNonKeyFrames", true)
                    },
                )
            },
        )
        put(
            "CodecProfiles",
            buildJsonArray {
                for ((codec, limit) in video.toSortedMap()) {
                    add(
                        buildJsonObject {
                            put("Type", "Video")
                            put("Codec", codec)
                            put(
                                "Conditions",
                                buildJsonArray {
                                    add(atMost("Width", limit.width))
                                    add(atMost("Height", limit.height))
                                    add(atMost("VideoBitDepth", if (limit.tenBit) 10 else 8))
                                },
                            )
                        },
                    )
                }
            },
        )
        // Subtitles are not offered yet: none are asked for, so none are burned into a transcode.
        put("SubtitleProfiles", buildJsonArray {})
    }

    // A file the server cannot measure on this point is let through: refusing every file with
    // a missing figure would transcode more than the phone needs.
    private fun atMost(property: String, value: Int) = buildJsonObject {
        put("Condition", "LessThanEqual")
        put("Property", property)
        put("Value", "$value")
        put("IsRequired", false)
    }
}
