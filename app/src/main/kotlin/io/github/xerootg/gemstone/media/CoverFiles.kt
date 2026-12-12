package io.github.xerootg.gemstone.media

import io.github.xerootg.gemstone.data.HashedFiles
import java.io.File

/**
 * Server covers as they were last fetched, kept as files in [dir] (the app's cache, which Android
 * may empty when the phone runs short) so lists keep their covers while offline. A cover is kept
 * by its artwork and size step only, never by its address, which may carry a sign-in. Held to
 * [limitBytes], the least recently shown going first. Read and written off the main thread only.
 */
class CoverFiles(dir: File, limitBytes: Long = LIMIT_BYTES) {
    private val files = HashedFiles(dir, limitBytes)

    /** The bytes kept for [artwork] at [step], or null. */
    fun read(artwork: String, step: Int): ByteArray? = files.read("$step|$artwork")

    /** Keeps [bytes] for [artwork] at [step]; a full disk only means it is fetched again next time. */
    fun write(artwork: String, step: Int, bytes: ByteArray) = files.write("$step|$artwork", bytes)

    companion object {
        /** How much room the kept covers take at most. */
        const val LIMIT_BYTES = 64L shl 20
    }
}
