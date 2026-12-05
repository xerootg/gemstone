package io.github.xerootg.zunelauncher.sources.ytmusic

import io.github.xerootg.zunelauncher.media.Album
import io.github.xerootg.zunelauncher.media.Artist
import io.github.xerootg.zunelauncher.media.Genre
import io.github.xerootg.zunelauncher.media.LateAddress
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.MediaSource
import io.github.xerootg.zunelauncher.media.Shelf
import io.github.xerootg.zunelauncher.media.SourceAccess
import io.github.xerootg.zunelauncher.media.Stream
import io.github.xerootg.zunelauncher.media.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The catalogue's songs as the player sees them. It lists nothing in the library; it only turns a
 * queued song into a playable address, inside the player and at the moment it loads, as server
 * sources do, so no stream address ever sits in a queued item. Covers come through it too, so a
 * song still queued after the catalogue is switched off asks the service for nothing.
 *
 * A found address is kept in memory until shortly before it runs out, so the player asking twice
 * as it starts a song (what kind of stream, then the stream) finds it once. A song that cannot be
 * resolved is passed over, the queue moving on; see [passesOver].
 */
internal class YtMusicSource(private val streams: AudioStreams, private val clock: () -> Long = System::currentTimeMillis) : MediaSource {
    override val name = NAME
    override val shelves: Set<Shelf> = emptySet()
    override val access: StateFlow<SourceAccess> = MutableStateFlow(SourceAccess(audio = false, video = false))
    override val revision: StateFlow<Int> = MutableStateFlow(0)

    private class Kept(val offer: AudioOffer, val until: Long)

    // Least used dropped first. Guarded by itself.
    private val kept = object : LinkedHashMap<String, Kept>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Kept>) = size > KEPT
    }

    override suspend fun artists(): List<Artist> = emptyList()
    override suspend fun albums(within: MediaId, limit: Int): List<Album> = emptyList()
    override suspend fun albumPage(from: Int, count: Int): List<Album> = emptyList()
    override suspend fun tracks(within: MediaId): List<Track> = emptyList()
    override suspend fun trackPage(from: Int, count: Int): List<Track> = emptyList()
    override suspend fun genres(): List<Genre> = emptyList()

    override suspend fun stream(id: MediaId): Stream? {
        if (id.source != NAME || id.kind != MediaId.Kind.Track) return null
        synchronized(kept) { kept[id.key]?.takeIf { it.until > clock() }?.let { return Stream(it.offer.url, it.offer.headers) } }
        val offer = withTimeoutOrNull(RESOLVE_MS) {
            try {
                runInterruptible(Dispatchers.IO) { AudioChoice.best(streams.offers(id.key)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Whatever the extractor throws, the song simply cannot be played now.
                null
            }
        } ?: return null
        synchronized(kept) { kept[id.key] = Kept(offer, untilOf(offer.url)) }
        return Stream(offer.url, offer.headers)
    }

    override suspend fun cover(artwork: String, sizePx: Int): Stream? {
        if (LateAddress.artSourceOf(artwork) != NAME) return null
        val url = LateAddress.artKeyOf(artwork)?.takeIf { it.startsWith("https://") } ?: return null
        return Stream(sized(url, sizePx))
    }

    override fun passesOver(id: MediaId) = id.source == NAME

    override fun forgetStream(id: MediaId): Boolean = synchronized(kept) { kept.remove(id.key) != null }

    // A stream address says when it runs out in its "expire" parameter, in seconds; it is let go a
    // little before. One that does not say is kept for a short while only.
    private fun untilOf(url: String): Long {
        val expires = Regex("[?&]expire=(\\d+)").find(url)?.groupValues?.get(1)?.toLongOrNull()?.times(1000)
        return expires?.minus(EARLY_MS)?.coerceAtMost(clock() + LONGEST_MS) ?: (clock() + SHORT_MS)
    }

    companion object {
        /** The source part of every id the catalogue hands out. */
        const val NAME = "ytmusic"

        private const val KEPT = 32
        private const val RESOLVE_MS = 30_000L
        private const val EARLY_MS = 5 * 60_000L
        private const val LONGEST_MS = 5 * 60 * 60_000L
        private const val SHORT_MS = 20 * 60_000L

        /** A picture's address asked at about [sizePx] across, where its address says its size ("=w60-h60" or "=s60"). */
        fun sized(url: String, sizePx: Int): String =
            url.replace(Regex("=w\\d+-h\\d+")) { "=w$sizePx-h$sizePx" }.replace(Regex("=s\\d+(?=-|$)")) { "=s$sizePx" }
    }
}
