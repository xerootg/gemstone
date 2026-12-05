package io.github.xerootg.zunelauncher.sources.fdroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class HashesTest {
    // SHA-256 of "abc", as published with the algorithm.
    private val abc = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    @Test
    fun bytesHashAsLowerCaseHex() {
        assertEquals(abc, sha256Hex("abc".toByteArray()))
    }

    @Test
    fun copyingHashesWhatWentThrough() {
        val out = ByteArrayOutputStream()
        val seen = ArrayList<Long>()
        assertEquals(abc, copyHashed(ByteArrayInputStream("abc".toByteArray()), out, 3) { seen += it })
        assertEquals("abc", out.toString())
        assertEquals(listOf(3L), seen)
    }

    @Test
    fun copyingMoreThanTheLimitIsRefused() {
        assertThrows(TooLong::class.java) { copyHashed(ByteArrayInputStream("abcd".toByteArray()), ByteArrayOutputStream(), 3) }
    }
}
