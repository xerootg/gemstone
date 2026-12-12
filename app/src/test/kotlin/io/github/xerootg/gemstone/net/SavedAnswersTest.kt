package io.github.xerootg.gemstone.net

import io.github.xerootg.gemstone.data.HashedFiles
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SavedAnswersTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun anAnswerAskedForBeforeAClearIsNeverSavedEvenWhenTheClearComesDuringTheFirstRead() = runBlocking {
        val io = HeldDispatcher()
        val saved = SavedAnswers(HashedFiles(folder.newFolder("answers"), SavedAnswers.LIMIT_BYTES), io) { 1L }
        val reading = async(start = CoroutineStart.UNDISPATCHED) {
            saved.cacheFirst("list", fetch = { "old account".toByteArray() }, parse = { it.toString(Charsets.UTF_8) })
        }
        // The read of what is saved has not run yet when the account is let go.
        assertEquals(1, io.queue.size)
        saved.clear()
        while (!reading.isCompleted) {
            while (io.queue.isNotEmpty()) io.run()
            yield()
        }
        assertEquals("old account", reading.await().value)
        assertNull(saved.read("list"))
    }
}
