package io.github.xerootg.gemstone.music

import io.github.xerootg.gemstone.ui.Dimmed
import io.github.xerootg.gemstone.ui.hangFrom
import io.github.xerootg.gemstone.ui.RowText
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import io.github.xerootg.gemstone.media.MediaVolume
import io.github.xerootg.gemstone.media.Playable
import io.github.xerootg.gemstone.media.Playback
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.RoundButton
import io.github.xerootg.gemstone.ui.RoundSpec
import io.github.xerootg.gemstone.ui.ScrimOvershoot
import io.github.xerootg.gemstone.ui.GemCanvas
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.onCanvas

/** The big transport buttons light a moment into the press, so a passing touch does not flash them. */
private const val TransportGlowDelay = 18

/**
 * How wide the volume level may be, in units, so it never runs under the volume down mark: room
 * for two digits at full size, so only a three-digit level steps down.
 */
private const val VolumeRoom = 108f

/**
 * The transport over now playing, brought up by tapping the cover: volume up across the top,
 * previous, play or pause and next through the middle, volume down across the bottom, with the
 * song and artist above the middle band, the times under it and the volume level beside the
 * down button. The pieces stack to exactly the 480 units of an upright canvas; on a taller
 * screen the stack stays in the middle and the room above and below is left to [onDismiss].
 *
 * The scrim behind is the theme's background, lightest in the middle and nearly solid at the
 * edges, so in light mode it is a light wash under dark controls. A tap on it closes the
 * overlay. [onTouch] is told of every press, so the wait before it hides starts again.
 */
@Composable
fun TransportOverlay(
    playback: Playback,
    item: Playable,
    onTouch: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val ongoing by playback.ongoing.collectAsState()
    val upNext by playback.upNext.collectAsState()
    val position by playback.positionMs.collectAsState()
    val duration by playback.durationMs.collectAsState()
    val context = LocalContext.current
    val volume = remember(context) { MediaVolume(context) }
    DisposableEffect(volume) {
        val stop = volume.watch()
        onDispose { stop() }
    }
    val level by volume.level.collectAsState()
    Box(
        modifier
            .fillMaxSize()
            .drawBehind {
                val shade = palette.background
                // Drawn larger than the screen, as the other scrims are, so the far edge of the
                // turned card never shows an undimmed strip; the gradient keeps its drawn size.
                // Even through the middle half, where the buttons are, then darkening to the edge.
                scale(ScrimOvershoot) {
                    drawRect(
                        Brush.radialGradient(
                            0f to shade.copy(alpha = 0.706f),
                            0.51f to shade.copy(alpha = 0.706f),
                            1f to shade.copy(alpha = 0.98f),
                            radius = size.maxDimension / 2f / ScrimOvershoot,
                        ),
                    )
                }
            }
            .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "hide the controls", onClick = onDismiss),
    ) {
        GemCanvas(480f, alignment = Alignment.Center) {
            val fixedLine = "this phone sets its own media volume"
            RoundButton(
                GemIcon.VolumeUp,
                RoundSpec.TransportVolume,
                enabled = !volume.fixed,
                glowDelay = TransportGlowDelay,
                description = if (volume.fixed) "volume up; $fixedLine" else "volume up",
                iconAlignment = Alignment.TopCenter,
                iconPadding = PaddingValues(top = gemUnits(40f)),
            ) {
                onTouch()
                volume.raise()
            }
            RoundButton(
                GemIcon.VolumeDown,
                RoundSpec.TransportVolume,
                Modifier.offset(y = gemUnits(296f)),
                enabled = !volume.fixed,
                glowDelay = TransportGlowDelay,
                description = if (volume.fixed) "volume down; $fixedLine" else "volume down",
                iconAlignment = Alignment.TopCenter,
                iconPadding = PaddingValues(top = gemUnits(56f)),
            ) {
                onTouch()
                volume.lower()
            }
            // The skip cells reach into the volume bands at the sides, where the volume icons
            // are not, and are laid over them so a touch there skips. Previous hangs off the
            // left edge with its icon at its inner side; next mirrors it.
            // In spoken word previous and next jump within the item; see [jumpsOf].
            val jump = jumpsOf(item.spoken)
            RoundButton(
                jump?.back ?: GemIcon.Previous,
                RoundSpec.TransportSkip,
                Modifier.offset(x = gemUnits(-40f), y = gemUnits(120f)),
                glowDelay = TransportGlowDelay,
                caption = jump?.backCaption,
                description = jump?.backDescription ?: "previous song, or the start of this one",
                iconAlignment = Alignment.CenterEnd,
            ) {
                onTouch()
                playback.previous()
            }
            val hasNext = jump != null || upNext.isNotEmpty()
            RoundButton(
                jump?.ahead ?: GemIcon.Next,
                RoundSpec.TransportSkip,
                Modifier.offset(x = gemUnits(192f), y = gemUnits(120f)),
                enabled = hasNext,
                glowDelay = TransportGlowDelay,
                caption = jump?.aheadCaption,
                description = jump?.aheadDescription ?: if (hasNext) "next song" else "next song; this is the last one, turn on repeat to go round",
                iconAlignment = Alignment.CenterStart,
            ) {
                onTouch()
                playback.next()
            }
            RoundButton(
                if (ongoing) GemIcon.Pause else GemIcon.Play,
                RoundSpec.TransportPlay,
                Modifier.offset(x = gemUnits(80f), y = gemUnits(184f)),
                glowDelay = TransportGlowDelay,
                description = if (ongoing) "pause" else "play",
            ) {
                onTouch()
                playback.playPause()
            }
            val text = palette.text
            val wide = Modifier.width(gemUnits(256f))
            val left = Modifier.offset(x = gemUnits(8f))
            RowText(item.title, GemType.TransportSong, text, left.then(wide).hangFrom(132f, GemType.TransportSong))
            RowText(item.subtitle, GemType.TransportArtist, text, left.then(wide).hangFrom(158f, GemType.TransportArtist))
            Row(left.then(wide)) {
                RowText(formatTime(position), GemType.TransportTime, text, Modifier.weight(1f).hangFrom(304f, GemType.TransportTime))
                BasicText(
                    formatRemaining(position, duration),
                    Modifier.hangFrom(304f, GemType.TransportTime),
                    style = GemType.TransportTime.copy(color = text, textAlign = TextAlign.End).onCanvas(),
                    maxLines = 1,
                )
            }
            // The caption stands on the middle line, with the volume marks it names.
            RowText(
                if (volume.fixed) fixedLine else "volume",
                GemType.TransportCaption.copy(textAlign = TextAlign.Center),
                text.copy(alpha = Dimmed),
                Modifier.width(gemUnits(272f)).hangFrom(336f, GemType.TransportCaption),
            )
            if (!volume.fixed) {
                // Held to the room left of the down mark: a level too wide for it steps down in size.
                BasicText(
                    level.toString(),
                    left.width(gemUnits(VolumeRoom)).hangFrom(352f, GemType.TransportVolume),
                    style = GemType.TransportVolume.copy(color = text).onCanvas(),
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = GemType.TransportTime.fontSize.onCanvas(),
                        maxFontSize = GemType.TransportVolume.fontSize.onCanvas(),
                    ),
                )
            }
        }
    }
}
