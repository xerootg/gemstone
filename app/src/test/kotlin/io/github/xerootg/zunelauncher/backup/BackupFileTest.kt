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
        val text = String(file, Charsets.ISO_8859_1)
        val huge = text.replace("\"memoryKiB\":8192", "\"memoryKiB\":9999999").toByteArray(Charsets.ISO_8859_1)
        // The header's length changed with it, so its two length bytes are set to match.
        val length = huge.size - file.size + (((file[9].toInt() and 0xFF) shl 8) or (file[10].toInt() and 0xFF))
        huge[9] = (length shr 8).toByte()
        huge[10] = length.toByte()
        assertEquals(Opened.WrongOrDamaged, BackupFile.open(huge, passphrase))
    }

    @Test
    fun `a header naming another key recipe is taken as damaged`() {
        val file = BackupFile.seal(plain, passphrase, FastKdf)
        val other = String(file, Charsets.ISO_8859_1).replace("argon2id", "argon2xx").toByteArray(Charsets.ISO_8859_1)
        assertEquals(Opened.WrongOrDamaged, BackupFile.open(other, passphrase))
    }
}
