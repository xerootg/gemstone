package io.github.xerootg.zunelauncher.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupFileTest {
    private val plain = "every setting".toByteArray()
    private val passphrase = "a long enough passphrase".toCharArray()

    @Test
    fun `opens under its default parameters`() {
        val file = BackupFile.seal(plain, passphrase)
        assertEquals(KdfParams.Default, BackupFile.params(file))
        assertArrayEquals(plain, (BackupFile.open(file, passphrase) as Opened.Plain).bytes)
    }

    @Test
    fun `the key's parameters are read from the header`() {
        val params = KdfParams(memoryKiB = 9 * 1024, iterations = 2, parallelism = 2)
        val file = BackupFile.seal(plain, passphrase, params)
        assertEquals(params, BackupFile.params(file))
        assertArrayEquals(plain, (BackupFile.open(file, passphrase) as Opened.Plain).bytes)
    }

    @Test
    fun `the passphrase is left as it was`() {
        val typed = passphrase.copyOf()
        BackupFile.open(BackupFile.seal(plain, typed, FastKdf), typed)
        assertArrayEquals(passphrase, typed)
    }

    @Test
    fun `each file has its own salt and nonce`() {
        val one = BackupFile.seal(plain, passphrase, FastKdf)
        val two = BackupFile.seal(plain, passphrase, FastKdf)
        assertTrue(!one.contentEquals(two))
    }

    @Test
    fun `a header asking for more memory than any file made here is taken as damaged, not worked through`() {
        val file = BackupFile.seal(plain, passphrase, FastKdf)
        val huge = withHeader(file) { it.replace("\"memoryKiB\":8192", "\"memoryKiB\":9999999") }
        assertEquals(Opened.WrongOrDamaged, BackupFile.open(huge, passphrase))
    }

    // [file] with its JSON header changed by [change], and the header's two length bytes set to match.
    private fun withHeader(file: ByteArray, change: (String) -> String): ByteArray {
        val length = ((file[9].toInt() and 0xFF) shl 8) or (file[10].toInt() and 0xFF)
        val header = change(String(file, 11, length, Charsets.UTF_8)).toByteArray(Charsets.UTF_8)
        val prefix = file.copyOfRange(0, 11).also {
            it[9] = (header.size shr 8).toByte()
            it[10] = header.size.toByte()
        }
        return prefix + header + file.copyOfRange(11 + length, file.size)
    }

    @Test
    fun `a header asking for more than twice the default memory is refused`() {
        val file = BackupFile.seal(plain, passphrase, FastKdf)
        for (memory in listOf(256 * 1024, 128 * 1024 + 1)) {
            assertEquals(Opened.WrongOrDamaged, BackupFile.open(withHeader(file) { it.replace("\"memoryKiB\":8192", "\"memoryKiB\":$memory") }, passphrase))
        }
        assertEquals(KdfParams(128 * 1024, 1, 1), BackupFile.params(withHeader(file) { it.replace("\"memoryKiB\":8192", "\"memoryKiB\":131072") }))
    }

    @Test
    fun `the header is bound to the payload even where a change leaves the key and nonce alone`() {
        val file = BackupFile.seal(plain, passphrase, FastKdf)
        // A space the JSON reader skips and a field it ignores: the same recipe and nonce, read
        // from a header that is no longer the one sealed with the payload.
        for (change in listOf<(String) -> String>({ "{ " + it.drop(1) }, { it.dropLast(1) + ",\"note\":\"x\"}" })) {
            val changed = withHeader(file, change)
            assertEquals(FastKdf, BackupFile.params(changed))
            assertEquals(Opened.WrongOrDamaged, BackupFile.open(changed, passphrase))
        }
    }

    @Test
    fun `a header naming another key recipe is taken as damaged`() {
        val file = BackupFile.seal(plain, passphrase, FastKdf)
        val other = String(file, Charsets.ISO_8859_1).replace("argon2id", "argon2xx").toByteArray(Charsets.ISO_8859_1)
        assertEquals(Opened.WrongOrDamaged, BackupFile.open(other, passphrase))
    }
}
