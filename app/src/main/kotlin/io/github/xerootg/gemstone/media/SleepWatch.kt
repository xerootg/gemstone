package io.github.xerootg.gemstone.media

import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * The playback service's side of the [SleepTimer]: tells it when playback starts and stops, so
 * minutes count only while something plays; fades the player out over the last half minute and
 * pauses it when the minutes run out; and for the end of what plays now, has the player pause
 * at the end of the item. Music, podcasts and audiobooks all play through this one player, so
 * one timer serves them all. Everything runs on the main thread, as the player wants.
 */
@OptIn(UnstableApi::class)
class SleepWatch(private val player: ExoPlayer, private val timer: SleepTimer) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = timer.playing(isPlaying)

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && timer.state.value == SleepState.AtEnd) {
                timer.ran()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            // The queue ran out by itself: there is nothing left for a timer to stop.
            if (playbackState == Player.STATE_ENDED) timer.cancel()
        }
    }

    fun start() {
        player.addListener(listener)
        timer.playing(player.isPlaying)
        scope.launch {
            timer.state.collectLatest { state ->
                player.pauseAtEndOfMediaItems = state == SleepState.AtEnd
                if (state !is SleepState.Counting) {
                    player.volume = 1f
                    return@collectLatest
                }
                // The player, not the screen that set the timer, says whether minutes count.
                timer.playing(player.isPlaying)
                count()
            }
        }
    }

    // Looks at the timer each second, and often near the end so the fade is smooth. While paused
    // nothing can change until playback starts again, which starts this afresh.
    private suspend fun count() {
        while (true) {
            val left = timer.leftMs() ?: return
            if (left <= 0L) {
                player.pause()
                player.volume = 1f
                timer.ran()
                return
            }
            player.volume = sleepVolume(left)
            if ((timer.state.value as? SleepState.Counting)?.since == null) return
            delay(if (left > SleepFadeMs + LookMs) minOf(left - SleepFadeMs, LookMs) else FadeStepMs)
        }
    }

    fun stop() {
        scope.cancel()
        player.removeListener(listener)
    }

    private companion object {
        const val LookMs = 1_000L
        const val FadeStepMs = 100L
    }
}
