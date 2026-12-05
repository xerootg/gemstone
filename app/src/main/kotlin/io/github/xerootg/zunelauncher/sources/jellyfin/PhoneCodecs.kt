package io.github.xerootg.zunelauncher.sources.jellyfin

import android.media.MediaCodecList
import android.util.Log

/**
 * The video and sound formats this phone has decoders for, by Jellyfin's names for them. Read
 * once from the phone's codec list; a phone that will not say is taken to play only what every
 * Android phone plays.
 */
internal class PhoneCodecs(val video: Set<String>, val audio: Set<String>) {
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

        val probed: PhoneCodecs by lazy { probe() }

        private fun probe(): PhoneCodecs = try {
            val types = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filterNot { it.isEncoder }
                .flatMapTo(HashSet()) { info -> info.supportedTypes.map { it.lowercase() } }
            PhoneCodecs(VIDEO.filterKeys { it in types }.values.toSet(), AUDIO.filterKeys { it in types }.values.toSet())
        } catch (e: Exception) {
            Log.w("PhoneCodecs", "cannot read the codec list: ${e.javaClass.simpleName}")
            PhoneCodecs(setOf("h264"), setOf("aac", "mp3"))
        }
    }
}
