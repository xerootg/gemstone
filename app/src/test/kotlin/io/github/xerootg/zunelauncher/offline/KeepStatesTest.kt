package io.github.xerootg.zunelauncher.offline

import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.scheduler.Requirements
import org.junit.Assert.assertEquals
import org.junit.Test

class KeepStatesTest {
    private fun part(state: Int, percent: Float = 0f) = PartDownload(state, percent)

    @Test
    fun keptOnlyWhenEveryFileIsDone() {
        assertEquals(KeepState.Kept, KeepStates.of(listOf(part(Download.STATE_COMPLETED)), 1, 0, null))
        // A book whose other files are not asked for yet is not kept yet.
        assertEquals(KeepState.Queued, KeepStates.of(listOf(part(Download.STATE_COMPLETED)), 3, 0, null))
    }

    @Test
    fun aFailureSaysWhy() {
        assertEquals(KeepState.Failed("the server no longer has it"), KeepStates.of(listOf(part(Download.STATE_FAILED)), 1, 0, "the server no longer has it"))
        assertEquals("could not keep it: the server no longer has it", KeepStates.lineOf(KeepState.Failed("the server no longer has it")))
    }

    @Test
    fun waitingForWifiIsToldApartFromWaitingForAnyConnection() {
        assertEquals(KeepState.Waiting(unmetered = true), KeepStates.of(listOf(part(Download.STATE_QUEUED)), 1, Requirements.NETWORK_UNMETERED, null))
        assertEquals(KeepState.Waiting(unmetered = false), KeepStates.of(listOf(part(Download.STATE_QUEUED)), 1, Requirements.NETWORK, null))
    }

    @Test
    fun progressRunsAcrossTheFiles() {
        val state = KeepStates.of(listOf(part(Download.STATE_COMPLETED), part(Download.STATE_DOWNLOADING, 50f)), 2, 0, null)
        assertEquals(KeepState.Getting(75), state)
    }
}
