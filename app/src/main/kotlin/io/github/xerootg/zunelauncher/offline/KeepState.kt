package io.github.xerootg.zunelauncher.offline

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.scheduler.Requirements

/** How keeping one item is going. */
sealed interface KeepState {
    /** Every file of it is on the phone. */
    data object Kept : KeepState

    /** Downloading, [percent] of the way. */
    data class Getting(val percent: Int) : KeepState

    /** Waiting for other items to finish first. */
    data object Queued : KeepState

    /** Waiting for a connection allowed to download: one that is not metered when [unmetered]. */
    data class Waiting(val unmetered: Boolean) : KeepState

    /** Its download failed, and [line] says why. */
    data class Failed(val line: String) : KeepState
}

/** One file's download as far as an item's state goes: its Media3 state and how far it got. */
internal class PartDownload(val state: Int, val percent: Float)

@OptIn(UnstableApi::class)
internal object KeepStates {
    /**
     * An item's state from its files' downloads: [expected] is how many files it has, as far as
     * is known yet (one until its source has said); [notMet] is what the downloads wait for, as
     * Media3 reports it; [failure] is the line kept from its last failure.
     */
    fun of(parts: List<PartDownload>, expected: Int, notMet: Int, failure: String?): KeepState = when {
        parts.size >= expected && parts.all { it.state == Download.STATE_COMPLETED } -> KeepState.Kept
        failure != null -> KeepState.Failed(failure)
        parts.any { it.state == Download.STATE_FAILED } -> KeepState.Failed(OfflineRules.failureLine(null))
        notMet != 0 -> KeepState.Waiting(unmetered = notMet and Requirements.NETWORK_UNMETERED != 0 && notMet and Requirements.NETWORK == 0)
        parts.any { it.state == Download.STATE_DOWNLOADING } -> KeepState.Getting(percentOf(parts, expected))
        else -> KeepState.Queued
    }

    // Files not yet started count as nothing done; a file whose progress is not known counts as half.
    private fun percentOf(parts: List<PartDownload>, expected: Int): Int {
        val done = parts.sumOf { p ->
            when {
                p.state == Download.STATE_COMPLETED -> 100.0
                p.percent < 0f -> 50.0
                else -> p.percent.toDouble()
            }
        }
        return (done / maxOf(expected, parts.size)).toInt().coerceIn(0, 99)
    }

    /** The one line an item's row shows for [state]. */
    fun lineOf(state: KeepState): String = when (state) {
        KeepState.Kept -> "on the phone"
        is KeepState.Getting -> "keeping it: ${state.percent}%"
        KeepState.Queued -> "waiting its turn to be kept"
        is KeepState.Waiting -> if (state.unmetered) "waiting for wi-fi to be kept" else "waiting for a connection to be kept"
        is KeepState.Failed -> "could not keep it: ${state.line}"
    }
}
