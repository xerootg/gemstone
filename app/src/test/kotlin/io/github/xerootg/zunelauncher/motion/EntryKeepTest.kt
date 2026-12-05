package io.github.xerootg.zunelauncher.motion

import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryKeepTest {
    @Test
    fun theSameInputsGiveBackTheKeptValue() {
        val keep = EntryKeep()
        val first = keep.keep("shelf", listOf("rock")) { Any() }
        assertSame(first, keep.keep("shelf", listOf("rock")) { Any() })
        keep.close()
    }

    @Test
    fun replacingAValueStopsTheWorkItStarted() {
        val keep = EntryKeep()
        var work: Job? = null
        keep.keep("shelf", listOf("rock")) { work = launch { awaitCancellation() } }
        keep.keep("shelf", listOf("jazz")) { launch { awaitCancellation() } }
        assertTrue(work!!.isCancelled)
        keep.close()
    }

    @Test
    fun closingStopsTheCurrentValuesWork() {
        val keep = EntryKeep()
        var work: Job? = null
        keep.keep("shelf", listOf("rock")) { work = launch { awaitCancellation() } }
        assertFalse(work!!.isCancelled)
        keep.close()
        assertTrue(work!!.isCancelled)
    }
}
