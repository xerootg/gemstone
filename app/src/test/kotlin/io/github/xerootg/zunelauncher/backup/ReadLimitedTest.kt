package io.github.xerootg.zunelauncher.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

class ReadLimitedTest {
    @Test
    fun `a file up to the limit is read whole`() {
        val bytes = ByteArray(200_000) { it.toByte() }
        assertArrayEquals(bytes, readLimited(ByteArrayInputStream(bytes), most = bytes.size))
        assertArrayEquals(ByteArray(0), readLimited(ByteArrayInputStream(ByteArray(0))))
    }

    @Test
    fun `a file past the limit is refused after reading at most one byte beyond it`() {
        var served = 0L
        // Endless, as a file far too large looks from here.
        val endless = object : InputStream() {
            override fun read(): Int = 0.also { served++ }
            override fun read(b: ByteArray, off: Int, len: Int): Int = len.also { served += it }
        }
        assertNull(readLimited(endless))
        assertTrue("read $served bytes", served <= BackupFile.MOST_BYTES + 1L)
    }

    @Test
    fun `the limit takes any real export and refuses anything over sixteen megabytes`() {
        assertTrue(BackupFile.MOST_BYTES == 16 * 1024 * 1024)
        assertNull(readLimited(ByteArrayInputStream(ByteArray(BackupFile.MOST_BYTES + 1))))
    }
}
