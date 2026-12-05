package io.github.xerootg.zunelauncher.sources.jellyfin

import android.annotation.SuppressLint
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import android.util.Log

/**
 * The largest picture a phone decodes in one video format, and whether it decodes that format's
 * ten-bit profile. A file over either limit has the right codec name and still cannot play here.
 */
internal data class VideoLimit(val width: Int, val height: Int, val tenBit: Boolean)

/**
 * The video and sound formats this phone has decoders for, by Jellyfin's names for them, with
 * the limits of the best decoder for each video format. Read once from the phone's codec list; a
 * phone that will not say is taken to play only what every Android phone plays.
 */
internal class PhoneCodecs(val video: Map<String, VideoLimit>, val audio: Set<String>) {
    companion object {
        private val VIDEO = mapOf(
            "video/avc" to "h264",
            "video/hevc" to "hevc",
            "video/x-vnd.on2.vp9" to "vp9",
            "video/av01" to "av1",
        )
        private val AUDIO = mapOf(
            "audio/mp4a-latm" to "aac",
            "audio/mpeg" to "mp3",
            "audio/opus" to "opus",
            "audio/flac" to "flac",
            "audio/vorbis" to "vorbis",
            "audio/ac3" to "ac3",
            "audio/eac3" to "eac3",
        )

        // Each format's ten-bit profiles, plain and HDR, as the codec list names them. Some are
        // newer than the oldest phone this runs on; they are plain numbers, which an older
        // phone's decoders simply never list.
        @SuppressLint("InlinedApi")
        private val TEN_BIT = mapOf(
            "video/avc" to setOf(CodecProfileLevel.AVCProfileHigh10),
            "video/hevc" to setOf(CodecProfileLevel.HEVCProfileMain10, CodecProfileLevel.HEVCProfileMain10HDR10, CodecProfileLevel.HEVCProfileMain10HDR10Plus),
            "video/x-vnd.on2.vp9" to setOf(CodecProfileLevel.VP9Profile2, CodecProfileLevel.VP9Profile2HDR, CodecProfileLevel.VP9Profile2HDR10Plus),
            "video/av01" to setOf(CodecProfileLevel.AV1ProfileMain10, CodecProfileLevel.AV1ProfileMain10HDR10, CodecProfileLevel.AV1ProfileMain10HDR10Plus),
        )

        // Picture sizes tried from the largest down, at a film's frame rate. A decoder's widths
        // and heights are each given up to a limit that also covers portrait, so their product
        // overstates what it takes; asking for whole sizes does not.
        private val SIZES = listOf(4096 to 2160, 3840 to 2160, 2560 to 1440, 1920 to 1080, 1280 to 720, 854 to 480)

        private const val FILM_FPS = 30.0

        val probed: PhoneCodecs by lazy { probe() }

        /** Every Android phone decodes H.264 up to 1080p in eight bits. */
        val BASELINE = PhoneCodecs(mapOf("h264" to VideoLimit(1920, 1080, tenBit = false)), setOf("aac", "mp3"))

        private fun probe(): PhoneCodecs = try {
            val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filterNot { it.isEncoder }
            val video = HashMap<String, VideoLimit>()
            val audio = HashSet<String>()
            for (info in decoders) {
                for (type in info.supportedTypes.map { it.lowercase() }) {
                    AUDIO[type]?.let(audio::add)
                    val name = VIDEO[type] ?: continue
                    val limit = limitOf(info.getCapabilitiesForType(type), TEN_BIT.getValue(type)) ?: continue
                    video[name] = video[name]?.let { better(it, limit) } ?: limit
                }
            }
            PhoneCodecs(video, audio)
        } catch (e: Exception) {
            Log.w("PhoneCodecs", "cannot read the codec list: ${e.javaClass.simpleName}")
            BASELINE
        }

        private fun limitOf(caps: CodecCapabilities, tenBitProfiles: Set<Int>): VideoLimit? {
            val sizes = caps.videoCapabilities ?: return null
            val (width, height) = SIZES.firstOrNull { (w, h) -> sizes.areSizeAndRateSupported(w, h, FILM_FPS) } ?: return null
            return VideoLimit(width, height, caps.profileLevels.any { it.profile in tenBitProfiles })
        }

        // The most able decoder of a format: the largest picture, then ten bits. Its limits are
        // kept whole rather than mixed with another's, since one decoder taking large pictures
        // and another ten bits does not mean either takes a large ten-bit one.
        private fun better(a: VideoLimit, b: VideoLimit): VideoLimit {
            val areaA = a.width.toLong() * a.height
            val areaB = b.width.toLong() * b.height
            return if (areaB > areaA || (areaB == areaA && b.tenBit && !a.tenBit)) b else a
        }
    }
}
