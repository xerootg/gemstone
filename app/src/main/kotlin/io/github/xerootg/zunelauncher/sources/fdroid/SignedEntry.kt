package io.github.xerootg.zunelauncher.sources.fdroid

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.jar.JarFile

/** The catalogue was not what it should be: unsigned, signed by someone else, or altered. */
class CatalogueRefused(message: String) : IOException(message)

/**
 * Reads [name] from the signed jar [jar] and gives its bytes only if the jar's signature covers
 * that file and was made with the certificate whose SHA-256 is [fingerprint].
 *
 * Reading the file through a verifying [JarFile] checks it against the signed manifest as it
 * goes and fails on any change; only once it has been read in full does the jar say who signed
 * it. A file the signature does not cover has no signers, and is refused like a wrong one.
 * Anything longer than [limit] bytes is refused without being read further.
 */
fun signedFile(jar: File, name: String, fingerprint: String, limit: Int = ENTRY_LIMIT): ByteArray {
    try {
        JarFile(jar, true).use { file ->
            val entry = file.getJarEntry(name) ?: throw CatalogueRefused("no $name in the signed file")
            val bytes = file.getInputStream(entry).use { input ->
                val out = ByteArrayOutputStream()
                try {
                    copyHashed(input, out, limit.toLong())
                } catch (e: TooLong) {
                    throw CatalogueRefused("$name is larger than it can be")
                }
                out.toByteArray()
            }
            val signers = entry.codeSigners ?: throw CatalogueRefused("$name is not signed")
            val pinned = signers.any { signer ->
                signer.signerCertPath.certificates.firstOrNull()?.let { sha256Hex(it.encoded).equals(fingerprint, ignoreCase = true) } == true
            }
            if (!pinned) throw CatalogueRefused("$name is signed with another certificate")
            return bytes
        }
    } catch (e: SecurityException) {
        // The verifying reader's way of saying the file does not match its signature.
        throw CatalogueRefused("$name does not match its signature")
    }
}

/** The entry is a short file; far more than this is not one. */
const val ENTRY_LIMIT = 1 shl 20
