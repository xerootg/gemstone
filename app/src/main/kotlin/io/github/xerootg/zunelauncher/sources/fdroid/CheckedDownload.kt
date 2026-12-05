package io.github.xerootg.zunelauncher.sources.fdroid

import io.github.xerootg.zunelauncher.sources.fetch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/**
 * Downloads [url] into [into] and keeps it only if it is exactly what the verified catalogue
 * promised: [size] bytes with the SHA-256 [sha256]. Gives whether it was kept; a file that does
 * not match, or that runs longer than [size], is deleted and false comes back. A download that
 * could not be made throws the IOException, and leaves no file either. [progress] hears the bytes
 * so far.
 */
suspend fun downloadChecked(http: OkHttpClient, url: String, into: File, sha256: String, size: Long, progress: (Long) -> Unit = {}): Boolean {
    var kept = false
    try {
        val got = try {
            http.fetch(Request.Builder().url(url).build()) { reply ->
                if (!reply.isSuccessful) throw ServerRefused(reply.code)
                val body = reply.body ?: throw IOException("no body")
                into.outputStream().use { out -> copyHashed(body.byteStream(), out, size, progress) }
            }
        } catch (e: TooLong) {
            return false
        }
        kept = got.equals(sha256, ignoreCase = true) && into.length() == size
        return kept
    } finally {
        if (!kept) into.delete()
    }
}
