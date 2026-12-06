package io.github.xerootg.zunelauncher.sources.ytmusic

/**
 * One audio-only stream on offer for a song: its address, type, how many bits a second, whether it
 * is one plain file, the headers its host wants with each request for it, and its [revision]: the
 * format's number and its length, which tell this file from the song's other formats.
 */
internal data class AudioOffer(
    val url: String,
    val mimeType: String?,
    val bitrate: Int,
    val progressive: Boolean,
    val headers: Map<String, String> = emptyMap(),
    val revision: String? = null,
) {
    // The address works as a key to the stream for hours; keep it out of anything that prints this.
    override fun toString() = "AudioOffer($mimeType, $bitrate)"
}

/** Finds the audio streams on offer for a song; empty when there are none, and throws when it cannot ask. */
internal fun interface AudioStreams {
    fun offers(videoId: String): List<AudioOffer>
}

/** Picks the stream to play from what is on offer. */
internal object AudioChoice {
    /**
     * The best stream this phone can play without help: one plain file (the player reads it as it
     * reads any server's file), AAC in MP4 first, as every Android phone decodes it, then Opus in
     * WebM, each at the highest rate offered. Null when nothing on offer is either.
     */
    fun best(offers: List<AudioOffer>): AudioOffer? = offers
        .filter { it.progressive && it.url.startsWith("https://") }
        .mapNotNull { offer -> rank(offer.mimeType)?.let { offer to it } }
        .sortedWith(compareBy<Pair<AudioOffer, Int>> { it.second }.thenByDescending { it.first.bitrate })
        .firstOrNull()?.first

    private fun rank(mimeType: String?): Int? = when (mimeType?.substringBefore(';')?.trim()) {
        "audio/mp4", "audio/m4a" -> 0
        "audio/webm" -> 1
        else -> null
    }
}
