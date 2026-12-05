package io.github.xerootg.zunelauncher.music

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import io.github.xerootg.zunelauncher.media.Playback
import io.github.xerootg.zunelauncher.media.SpokenPlayer
import io.github.xerootg.zunelauncher.ui.RoundButton
import io.github.xerootg.zunelauncher.ui.RoundSpec
import io.github.xerootg.zunelauncher.ui.ZuneIcon

/**
 * Previous, play or pause, and next, always on now playing when the owner chose so, in the
 * same round buttons as shuffle and repeat. The cells sit side by side, 100 units each, so the
 * icons stand on the columns of the controls under them. The row is wider than the canvas, so it
 * measures unbounded; otherwise the last cell would be squeezed into what the canvas has left.
 * Previous and next stay in place and dim when they lead nowhere ([skipsAvailable]).
 *
 * Play shows pause while the player means to play, buffering or held back included, because
 * that is what a press will do. In spoken word previous and next jump back and on by seconds
 * (see [jumpsOf]), and look it.
 */
@Composable
fun TransportRow(playback: Playback, modifier: Modifier = Modifier) {
    val ongoing by playback.ongoing.collectAsState()
    val hasPrevious by playback.hasPrevious.collectAsState()
    val position by playback.positionMs.collectAsState()
    val upNext by playback.upNext.collectAsState()
    val spoken = playback.current.collectAsState().value?.spoken == true
    val skips = skipsAvailable(hasPrevious, position, upNext.size, spoken)
    val jump = jumpsOf(spoken)
    Row(modifier.wrapContentWidth(Alignment.Start, unbounded = true)) {
        RoundButton(
            jump?.back ?: ZuneIcon.Previous,
            RoundSpec.NowPlayingSkip,
            enabled = skips.previous,
            ringAlpha = 0.6f,
            caption = jump?.backCaption,
            description = jump?.backDescription ?: if (skips.previous) "previous song, or the start of this one" else "previous song; this is the start of the first one",
        ) { playback.previous() }
        RoundButton(
            if (ongoing) ZuneIcon.Pause else ZuneIcon.Play,
            RoundSpec.NowPlayingPlay,
            Modifier.semantics { stateDescription = if (ongoing) "playing" else "paused" },
            ringAlpha = 0.6f,
            description = if (ongoing) "pause" else "play",
        ) { playback.playPause() }
        RoundButton(
            jump?.ahead ?: ZuneIcon.Next,
            RoundSpec.NowPlayingSkip,
            enabled = skips.next,
            ringAlpha = 0.6f,
            caption = jump?.aheadCaption,
            description = jump?.aheadDescription ?: if (skips.next) "next song" else "next song; this is the last one, turn on repeat to go round",
        ) { playback.next() }
    }
}

/**
 * How previous and next look while spoken word plays, where they jump back and on within the
 * item by the seconds the player steps (SpokenPlayer); null for music, where they skip songs.
 */
class Jumps(val back: ZuneIcon, val ahead: ZuneIcon, val backCaption: String, val aheadCaption: String) {
    val backDescription get() = "back $backCaption seconds"
    val aheadDescription get() = "on $aheadCaption seconds"
}

fun jumpsOf(spoken: Boolean): Jumps? = if (!spoken) {
    null
} else {
    Jumps(ZuneIcon.JumpBack, ZuneIcon.JumpAhead, "${SpokenPlayer.BACK_MS / 1000}", "${SpokenPlayer.FORWARD_MS / 1000}")
}
