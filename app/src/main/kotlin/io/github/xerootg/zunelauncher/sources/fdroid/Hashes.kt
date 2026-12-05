package io.github.xerootg.zunelauncher.sources.fdroid

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** SHA-256 of [bytes] as lower-case hex, the way the index writes it. */
fun sha256Hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

/**
 * Copies [input] into [output] and gives the SHA-256 of what went through. More than [limit]
 * bytes is refused part way, so a server cannot fill the phone by sending more than it should.
 * [progress] hears the bytes so far after each block.
 */
fun copyHashed(input: InputStream, output: OutputStream, limit: Long, progress: (Long) -> Unit = {}): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val block = ByteArray(BLOCK)
    var total = 0L
    while (true) {
        val n = input.read(block)
        if (n < 0) break
        total += n
        if (total > limit) throw TooLong(limit)
        digest.update(block, 0, n)
        output.write(block, 0, n)
        progress(total)
    }
    return digest.digest().toHex()
}

/** More came than the [limit] allowed. */
class TooLong(limit: Long) : IOException("more than the $limit bytes expected")

private const val BLOCK = 64 * 1024

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
