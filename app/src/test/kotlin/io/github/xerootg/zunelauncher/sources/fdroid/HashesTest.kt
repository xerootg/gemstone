package io.github.xerootg.zunelauncher.sources.fdroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

class HashesTest {
    // SHA-256 of "abc", as published with the algorithm.
    private val abc = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val file = File(Files.createTempDirectory("hash").toFile(), "app.apk").apply { writeText("abc") }

    @Test
    fun aFileMatchingItsHashAndSizeMatches() {
        assertEquals(abc, sha256Hex("abc".toByteArray()))
        assertTrue(matches(file, abc, 3))
        assertTrue(matches(file, abc.uppercase()))
    }

    @Test
    fun aFileWithAnotherHashDoesNotMatch() {
        assertFalse(matches(file, abc.replace('a', 'b'), 3))
    }

    @Test
    fun aFileOfAnotherSizeDoesNotMatch() {
        assertFalse(matches(file, abc, 4))
    }

    @Test
    fun aMissingFileDoesNotMatch() {
        assertFalse(matches(File(file.parentFile, "gone.apk"), abc))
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
