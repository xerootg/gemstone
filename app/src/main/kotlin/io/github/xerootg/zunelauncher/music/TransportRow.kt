package io.github.xerootg.zunelauncher.music

import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import io.github.xerootg.zunelauncher.media.Playback
import io.github.xerootg.zunelauncher.ui.RoundButton
import io.github.xerootg.zunelauncher.ui.RoundSpec
import io.github.xerootg.zunelauncher.ui.ZuneIcon

/**
 * Previous, play or pause, and next, always on now playing when the owner chose so, in the
 * same round buttons as shuffle and repeat. The cells sit side by side, 72, 96 and 72 units
 * wide, so the row spans the page's text margins with play in the middle of the screen.
 * Previous and next stay in place and dim when they lead nowhere ([skipsAvailable]).
 *
 * Play shows pause while the player means to play, buffering or held back included, because
 * that is what a press will do.
 */
@Composable
fun TransportRow(playback: Playback, modifier: Modifier = Modifier) {
    val ongoing by playback.ongoing.collectAsState()
    val hasPrevious by playback.hasPrevious.collectAsState()
    val position by playback.positionMs.collectAsState()
    val upNext by playback.upNext.collectAsState()
    val skips = skipsAvailable(hasPrevious, position, upNext.size)
    Row(modifier) {
        RoundButton(
            ZuneIcon.Previous,
            RoundSpec.NowPlayingSkip,
            enabled = skips.previous,
            ringAlpha = 0.6f,
            description = if (skips.previous) "previous song, or the start of this one" else "previous song; this is the start of the first one",
        ) { playback.previous() }
        RoundButton(
            if (ongoing) ZuneIcon.Pause else ZuneIcon.Play,
            RoundSpec.NowPlayingPlay,
            Modifier.semantics { stateDescription = if (ongoing) "playing" else "paused" },
            ringAlpha = 0.6f,
            description = if (ongoing) "pause" else "play",
        ) { playback.playPause() }
        RoundButton(
            ZuneIcon.Next,
            RoundSpec.NowPlayingSkip,
            enabled = skips.next,
            ringAlpha = 0.6f,
            description = if (skips.next) "next song" else "next song; this is the last one, turn on repeat to go round",
        ) { playback.next() }
    }
}
