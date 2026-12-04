package io.github.xerootg.zunelauncher.media

import androidx.media3.common.C
import androidx.media3.common.Player

enum class PlayState { Idle, Buffering, Playing, Paused, Ended }

enum class RepeatMode { Off, One, All }

/** The small decisions between the player's numbers and what screens show, kept testable. */
internal object PlaybackRules {
    /**
     * Playing only while sound is actually coming out. Waiting for data counts as buffering
     * only when the owner asked to play; a paused, ready player is paused, and so is one held
     * back by another app taking audio focus.
     */
    fun playState(playbackState: Int, playWhenReady: Boolean, isPlaying: Boolean): PlayState = when {
        isPlaying -> PlayState.Playing
        playbackState == Player.STATE_IDLE -> PlayState.Idle
        playbackState == Player.STATE_ENDED -> PlayState.Ended
        playbackState == Player.STATE_BUFFERING && playWhenReady -> PlayState.Buffering
        else -> PlayState.Paused
    }

    fun repeatMode(playerMode: Int): RepeatMode = when (playerMode) {
        Player.REPEAT_MODE_ONE -> RepeatMode.One
        Player.REPEAT_MODE_ALL -> RepeatMode.All
        else -> RepeatMode.Off
    }

    fun playerRepeatMode(mode: RepeatMode): Int = when (mode) {
        RepeatMode.Off -> Player.REPEAT_MODE_OFF
        RepeatMode.One -> Player.REPEAT_MODE_ONE
        RepeatMode.All -> Player.REPEAT_MODE_ALL
    }

    /** Where "play next" inserts: right after the current item, or at the start of an empty queue. */
    fun playNextIndex(queueSize: Int, currentIndex: Int): Int =
        if (queueSize == 0 || currentIndex < 0) 0 else (currentIndex + 1).coerceAtMost(queueSize)

    /** The player says "unknown" with a sentinel; screens get zero instead. */
    fun knownTime(ms: Long): Long = if (ms == C.TIME_UNSET || ms < 0) 0 else ms

    /** Index checks the player would otherwise answer with an exception. */
    fun validIndex(index: Int, queueSize: Int) = index in 0 until queueSize
}
