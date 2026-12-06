package io.github.xerootg.zunelauncher.backup

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * How hard the key is to work out from the passphrase: Argon2id with [memoryKiB] of memory,
 * [iterations] passes and [parallelism] lanes. Kept in each file's header, so a later version
 * can make new files harder and still open the old ones.
 */
data class KdfParams(val memoryKiB: Int, val iterations: Int, val parallelism: Int) {
    /** Whether a file asking for these could be one this launcher made, and opened without running out of memory. */
    val sensible get() = memoryKiB in MEMORY && iterations in ITERATIONS && parallelism in PARALLELISM

    companion object {
        /** 64 MiB and three passes: about a second or two on a phone, and costly to guess at in bulk. */
        val Default = KdfParams(memoryKiB = 64 * 1024, iterations = 3, parallelism = 1)

        // At most twice the default: more than this launcher's heap can spare is refused before
        // it is asked for, rather than run out of memory part way.
        private val MEMORY = 8 * 1024..128 * 1024
        private val ITERATIONS = 1..10
        private val PARALLELISM = 1..4
    }
}

/** What opening a file gave. */
sealed interface Opened {
    /** The payload; the caller clears [bytes] once it has read them. */
    class Plain(val bytes: ByteArray) : Opened

    /** Not a settings file at all. */
    data object NotSettings : Opened

    /** A settings file in a format newer than this launcher reads. */
    data object Newer : Opened

    /** The passphrase is wrong, or the file was changed or cut short: the two cannot be told apart. */
    data object WrongOrDamaged : Opened
}

/**
 * The settings file: a short plain header, then the payload sealed with AES-256-GCM under a key
 * made from the owner's passphrase with Argon2id. The header names the format version, the key's
 * recipe (its parameters and a random salt) and the random nonce, and is bound to the payload as
 * associated data, so a header changed in any way fails to open just as a changed payload does.
 * Nothing in it depends on the app, its signing key, the phone or its key store: any install of
 * any build that knows the format and the passphrase can open it.
 *
 * Layout: the eight magic bytes, one byte of format version, the header's length in two bytes
 * (big-endian), the header as JSON, then the ciphertext with its tag.
 */
object BackupFile {
    /**
     * The format's version. Raised whenever a file made by this version could not be read by an
     * older one: a new header field it needs, or a new kind of stored value in the payload.
     */
    const val VERSION = 1

    private val MAGIC = "HOMESETS".toByteArray(Charsets.US_ASCII)
    private const val KDF = "argon2id"
    private const val CIPHER = "aes-256-gcm"
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val KEY_BYTES = 32
    private const val TAG_BITS = 128
    private const val PREFIX = 8 + 1 + 2

    /** The largest file taken; far beyond any real settings, and small enough to read whole. */
    const val MOST_BYTES = 16 * 1024 * 1024

    @Serializable
    private data class Header(
        val kdf: String,
        val memoryKiB: Int,
        val iterations: Int,
        val parallelism: Int,
        val salt: String,
        val cipher: String,
        val nonce: String,
    )

    private val json = Json { ignoreUnknownKeys = true }

    /** Seals [plain] under [passphrase]; neither is changed or kept. */
    fun seal(plain: ByteArray, passphrase: CharArray, params: KdfParams = KdfParams.Default, random: SecureRandom = SecureRandom()): ByteArray {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val encoder = Base64.getEncoder()
        val header = json.encodeToString(
            Header.serializer(),
            Header(KDF, params.memoryKiB, params.iterations, params.parallelism, encoder.encodeToString(salt), CIPHER, encoder.encodeToString(nonce)),
        ).toByteArray(Charsets.UTF_8)
        val prefix = ByteBuffer.allocate(PREFIX + header.size).put(MAGIC).put(VERSION.toByte()).putShort(header.size.toShort()).put(header).array()
        val key = derive(passphrase, salt, params)
        val sealed = try {
            cipher(Cipher.ENCRYPT_MODE, key, nonce, prefix).doFinal(plain)
        } finally {
            key.fill(0)
        }
        return prefix + sealed
    }

    /** Opens [file] with [passphrase], which is not changed or kept. */
    fun open(file: ByteArray, passphrase: CharArray): Opened {
        val ok = when (val read = read(file)) {
            null -> return Opened.NotSettings
            Read.Newer -> return Opened.Newer
            Read.Damaged -> return Opened.WrongOrDamaged
            is Read.Ok -> read
        }
        val decoder = Base64.getDecoder()
        val salt = runCatching { decoder.decode(ok.header.salt) }.getOrNull()
        val nonce = runCatching { decoder.decode(ok.header.nonce) }.getOrNull()
        if (salt == null || salt.size != SALT_BYTES || nonce == null || nonce.size != NONCE_BYTES) return Opened.WrongOrDamaged
        val key = derive(passphrase, salt, ok.params)
        return try {
            Opened.Plain(cipher(Cipher.DECRYPT_MODE, key, nonce, ok.prefix).doFinal(file, ok.prefix.size, file.size - ok.prefix.size))
        } catch (e: AEADBadTagException) {
            Opened.WrongOrDamaged
        } finally {
            key.fill(0)
        }
    }

    /** The key's recipe as [file]'s header gives it, or null when it cannot be read; nothing is opened. */
    fun params(file: ByteArray): KdfParams? = (read(file) as? Read.Ok)?.params

    private sealed interface Read {
        data object Newer : Read
        data object Damaged : Read
        class Ok(val prefix: ByteArray, val header: Header) : Read {
            val params get() = KdfParams(header.memoryKiB, header.iterations, header.parallelism)
        }
    }

    // The header, checked as far as can be without the passphrase; null when the file does not
    // even start as a settings file. A header naming a recipe this version does not know, or one
    // that could not have been made here (as a huge memory cost would be), is taken as damaged
    // rather than worked through.
    private fun read(file: ByteArray): Read? {
        if (file.size < PREFIX || !file.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) return null
        val version = file[MAGIC.size].toInt() and 0xFF
        if (version > VERSION) return Read.Newer
        if (version < 1) return Read.Damaged
        val length = ((file[MAGIC.size + 1].toInt() and 0xFF) shl 8) or (file[MAGIC.size + 2].toInt() and 0xFF)
        if (file.size < PREFIX + length + TAG_BITS / 8) return Read.Damaged
        val header = try {
            json.decodeFromString(Header.serializer(), String(file, PREFIX, length, Charsets.UTF_8))
        } catch (e: Exception) {
            return Read.Damaged
        }
        val ok = Read.Ok(file.copyOfRange(0, PREFIX + length), header)
        if (header.kdf != KDF || header.cipher != CIPHER || !ok.params.sensible) return Read.Damaged
        return ok
    }

    private fun cipher(mode: Int, key: ByteArray, nonce: ByteArray, header: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(header)
        }

    // The passphrase goes to bytes without passing through a String, and those bytes are
    // cleared as soon as the key is made.
    private fun derive(passphrase: CharArray, salt: ByteArray, params: KdfParams): ByteArray {
        val encoded = Charsets.UTF_8.newEncoder().encode(CharBuffer.wrap(passphrase))
        val bytes = ByteArray(encoded.remaining()).also(encoded::get)
        if (encoded.hasArray()) encoded.array().fill(0)
        try {
            val generator = Argon2BytesGenerator()
            generator.init(
                Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                    .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                    .withSalt(salt)
                    .withMemoryAsKB(params.memoryKiB)
                    .withIterations(params.iterations)
                    .withParallelism(params.parallelism)
                    .build(),
            )
            return ByteArray(KEY_BYTES).also { generator.generateBytes(bytes, it) }
        } finally {
            bytes.fill(0)
        }
    }
}
