package io.github.xerootg.zunelauncher.offline

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.scheduler.Requirements
import io.github.xerootg.zunelauncher.media.LateAddress
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.Stream
import io.github.xerootg.zunelauncher.media.StreamShape
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** The small decisions of offline listening, kept testable. */
@OptIn(UnstableApi::class)
internal object OfflineRules {
    private const val MB = 1024L * 1024L
    private const val GB = 1024L * MB

    /** The sizes the automatic cache can be held to, smallest first. */
    val CacheSizes = listOf(500 * MB, 1 * GB, 2 * GB, 5 * GB, 10 * GB)

    /** What the automatic cache is held to until the owner picks another size. */
    const val DEFAULT_CACHE = 2 * GB

    /**
     * Whether items of this kind are cached and can be kept: audio only. Videos stream as they
     * always have, as a server may answer them with an adaptive stream whose pieces are not named
     * by the item. Every audio source hands out single files (or several heard in turn), never an
     * adaptive stream, so a cached audio item is always whole files under its own keys.
     */
    fun keepable(id: MediaId) = id.kind == MediaId.Kind.Track || id.kind == MediaId.Kind.Episode || id.kind == MediaId.Kind.Book

    /**
     * The cache key of file [part] of [id]: its late address, which names the item and its place
     * and nothing else, so no sign-in can reach the cache's index however the address is made.
     * The first file shares the item's own key, so an item in one file and the first of several
     * are found the same way.
     */
    fun keyOf(id: MediaId, part: Int = 0): String = if (part == 0) LateAddress.media(id) else LateAddress.part(id, part)

    /** The cache key for loading [address], or null when it is not a late address of an item that is cached. */
    fun keyFor(address: String): String? {
        val id = LateAddress.mediaOf(address)?.takeIf(::keepable) ?: return null
        return keyOf(id, LateAddress.partOf(address))
    }

    /** The item a cache key names. */
    fun itemOf(key: String): MediaId? = LateAddress.mediaOf(key)

    /**
     * What a download needs before it runs: any connection with mobile data allowed, and
     * otherwise one that is not metered, which is the default.
     */
    fun requirementsFor(mobileData: Boolean): Int = if (mobileData) Requirements.NETWORK else Requirements.NETWORK_UNMETERED

    /** How many files an item of [shape] is kept in. */
    fun partsOf(shape: StreamShape) = maxOf(1, shape.partsMs.size)

    /** Whether every file of [id], kept in the way [shape] says, is on the phone to its end. */
    fun complete(id: MediaId, shape: StreamShape, fullyCached: (String) -> Boolean) =
        (0 until partsOf(shape)).all { fullyCached(keyOf(id, it)) }

    /**
     * How a late item is read as it loads. When every file of it is on the phone, and its source
     * is still there to allow it, it plays from the phone without asking the source anything, so
     * it plays with no connection at all. Otherwise the source is asked, as before; if it has no
     * answer (the phone offline, say) but part of the item is on the phone, that part plays.
     */
    fun shapeToPlay(stored: StreamShape?, complete: Boolean, sourceThere: Boolean, ask: () -> Stream?): StreamShape {
        if (stored != null && complete && sourceThere) return stored
        val asked = ask()
        return when {
            asked != null -> StreamShape.of(asked)
            stored != null && sourceThere -> stored
            else -> StreamShape.of(null)
        }
    }

    /**
     * What to drop from the automatic cache to make room for [incoming] more bytes, oldest used
     * first, so that what is not kept fits in [limit]. Kept items count toward nothing and are
     * never dropped, however full the cache is.
     */
    fun <S> toEvict(oldestFirst: List<S>, keyOf: (S) -> String, sizeOf: (S) -> Long, kept: (String) -> Boolean, limit: Long, incoming: Long): List<S> {
        var held = oldestFirst.filterNot { kept(keyOf(it)) }.sumOf(sizeOf)
        val out = ArrayList<S>()
        for (span in oldestFirst) {
            if (held + incoming <= limit) break
            if (kept(keyOf(span))) continue
            out += span
            held -= sizeOf(span)
        }
        return out
    }

    /** The parts' lengths as kept in the cache's index, beside the item's first file. */
    fun encodeParts(partsMs: List<Long>): String = partsMs.joinToString(",")

    /** The parts' lengths read back; null when the text was not written by [encodeParts]. */
    fun decodeParts(text: String): List<Long>? =
        if (text.isEmpty()) emptyList() else text.split(',').map { it.toLongOrNull()?.takeIf { ms -> ms >= 0 } ?: return null }

    /** An amount of storage in a few plain words: "340 mb", "1.5 gb". */
    fun sizeWords(bytes: Long): String = when {
        bytes < MB -> if (bytes <= 0) "nothing" else "less than 1 mb"
        bytes < GB -> "${bytes / MB} mb"
        else -> {
            val tenths = (bytes * 10 + GB / 2) / GB
            if (tenths % 10 == 0L) "${tenths / 10} gb" else "${tenths / 10}.${tenths % 10} gb"
        }
    }

    /** Why a download did not finish, in a few words for its row; never the address or anything the server sent. */
    fun failureLine(error: Throwable?): String {
        var at: Throwable? = error
        while (at != null) {
            when {
                at is HttpDataSource.InvalidResponseCodeException -> return when (at.responseCode) {
                    401, 403 -> "the server turned the sign-in down"
                    404, 410 -> "the server no longer has it"
                    else -> "the server answered with an error"
                }
                at is FileNotFoundException || at.message?.contains("cannot be played now") == true -> return "its source cannot offer it now"
                at is UnknownHostException || at is ConnectException || at is SocketTimeoutException -> return "the server cannot be reached"
                at.message?.contains("ENOSPC") == true || at.message?.contains("No space") == true -> return "the phone is out of space"
                at is HttpDataSource.HttpDataSourceException -> return "the server cannot be reached"
            }
            at = at.cause
        }
        return if (error is IOException) "the download was cut off" else "the download stopped with an error"
    }
}
