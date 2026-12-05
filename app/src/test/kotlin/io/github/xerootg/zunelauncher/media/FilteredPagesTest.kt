package io.github.xerootg.zunelauncher.media

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class FilteredPagesTest {
    private var asked = 0

    // Ten items, every third left out, served a few at a time like a server's pages.
    private suspend fun page(from: Int, count: Int): List<Int> {
        asked++
        return LocalLibrary.pageOf((0 until 10).toList(), from, count)
    }

    @Test
    fun aShortPageFromLeavingItemsOutIsNotTheEnd() = runBlocking {
        val pages = FilteredPages(::page, { it % 3 != 0 }, pageSize = 4)
        assertEquals(listOf(1, 2, 4, 5), pages.get(0, 4))
        assertEquals(listOf(7, 8), pages.get(4, 4))
        assertEquals(emptyList<Int>(), pages.get(6, 4))
        // What was kept is not asked for again.
        val before = asked
        pages.get(0, 4)
        assertEquals(before, asked)
    }
}
