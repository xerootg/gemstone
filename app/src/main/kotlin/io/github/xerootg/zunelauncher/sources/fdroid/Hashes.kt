package io.github.xerootg.zunelauncher.sources.fdroid

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** SHA-256 of [bytes] as lower-case hex, the way the index writes it. */
fun sha256Hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

/** SHA-256 of the whole of [file], read a block at a time. */
fun sha256Hex(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val block = ByteArray(BLOCK)
        while (true) {
            val n = input.read(block)
            if (n < 0) break
            digest.update(block, 0, n)
        }
    }
    return digest.digest().toHex()
}

/**
 * Whether [file] is exactly what the verified index promised: [size] bytes, when the index says,
 * and the SHA-256 [expected]. Compared without regard to case, since hex is hex.
 */
fun matches(file: File, expected: String, size: Long? = null): Boolean =
    file.isFile && (size == null || file.length() == size) && sha256Hex(file).equals(expected, ignoreCase = true)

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
