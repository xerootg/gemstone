package io.github.xerootg.zunelauncher.media

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class MergedPagesTest {
    /** A sorted list served in pages, counting how often it is asked. */
    private class Paged(val items: List<String>) {
        var asked = 0
        suspend fun page(from: Int, count: Int): List<String> {
            asked++
            return LocalLibrary.pageOf(items, from, count)
        }
    }

    @Test
    fun mergesInNameOrderAcrossSources() = runBlocking {
        val a = Paged(listOf("apple", "cherry", "egg"))
        val b = Paged(listOf("Banana", "date"))
        val merged = MergedPages(listOf(a::page, b::page), { it }, pageSize = 2)
        assertEquals(listOf("apple", "Banana", "cherry"), merged.get(0, 3))
        assertEquals(listOf("date", "egg"), merged.get(3, 10))
        assertEquals(emptyList<String>(), merged.get(5, 10))
    }

    @Test
    fun asksEachSourceOnlyForWhatIsNeeded() = runBlocking {
        val a = Paged((1..1000).map { "a%04d".format(it) })
        val b = Paged((1..1000).map { "b%04d".format(it) })
        val merged = MergedPages(listOf(a::page, b::page), { it }, pageSize = 10)
        assertEquals(10, merged.get(0, 10).size)
        // One page from each, though only the first source's is used yet.
        assertEquals(1, a.asked)
        assertEquals(1, b.asked)
        // Asking again for what is merged costs nothing.
        merged.get(0, 10)
        assertEquals(1, a.asked)
    }

    @Test
    fun anEmptySourceEndsAtOnce() = runBlocking {
        val a = Paged(emptyList())
        val b = Paged(listOf("x"))
        val merged = MergedPages(listOf(a::page, b::page), { it })
        assertEquals(listOf("x"), merged.get(0, 50))
        assertEquals(1, a.asked)
    }
}
