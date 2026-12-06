package io.github.xerootg.gemstone.videos

import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.DpOffset
import io.github.xerootg.gemstone.ui.GemCanvasScope
import io.github.xerootg.gemstone.ui.hangFrom
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextAlign
import io.github.xerootg.gemstone.media.Playable
import io.github.xerootg.gemstone.media.Playback
import io.github.xerootg.gemstone.motion.LocalBack
import io.github.xerootg.gemstone.motion.GemMotion
import io.github.xerootg.gemstone.music.EmptyLine
import io.github.xerootg.gemstone.ui.RowText
import io.github.xerootg.gemstone.music.formatRemaining
import io.github.xerootg.gemstone.music.formatTime
import io.github.xerootg.gemstone.music.progressOf
import io.github.xerootg.gemstone.music.seekTarget
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.RoundButton
import io.github.xerootg.gemstone.ui.RoundSpec
import io.github.xerootg.gemstone.ui.GemCanvas
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.gemUnits
import kotlinx.coroutines.delay

/** The big transport buttons light a moment into the press, so a passing touch does not flash them. */
private const val TransportGlowDelay = 18

/** Where the line runs in its touch band, as a share of the band's height from its top. */
private const val LineAt = 26f / 40f

/**
 * The controls over the picture. Turned, they are laid out on a canvas 480 units wide that takes
 * the phone's whole width, the extra going between the parts at the sides ([turnedControls]);
 * upright, on a canvas 272 wide at full size ([uprightControls]). Back sits in the top left
 * corner of the room the system leaves, drawn up and out so its ring is cut by the corner, with
 * the title beside or under it and the zoom between fitting and filling at the other side;
 * previous, play or pause and next stand across the middle, and the line with its times along the
 * bottom. A scrim darkens the whole screen behind them, heavier toward the bottom where the times
 * sit. It is the theme's own background, so in light mode the scrim is a light wash that keeps
 * the theme's dark text readable. [onTouch] is told of every button press and seek, including
 * those made through accessibility services, so the auto-hide can start its wait again. The big
 * button shows pause while [ongoing], since that is what a press will do; [failed] adds a line
 * saying the video could not be played. [filled] is whether the picture fills the screen, which
 * [onZoom] turns over.
 */
@Composable
fun VideoControls(
    playback: Playback,
    item: Playable?,
    starting: Boolean,
    ongoing: Boolean,
    failed: Boolean,
    hasNext: Boolean,
    filled: Boolean,
    onZoom: () -> Unit,
    onTouch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val back = LocalBack.current
    val upright = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT
    Box(
        modifier.fillMaxSize().drawBehind {
            val shade = palette.background
            drawRect(Brush.verticalGradient(listOf(shade.copy(alpha = 0.55f * 0.8f), shade.copy(alpha = 0.96f * 0.8f))))
        },
    ) {
        val canvas: @Composable GemCanvasScope.() -> Unit = {
            val at = if (upright) uprightControls(spareHeight) else turnedControls(spareWidth)
            // Pushed up and out toward the corner, its ring and halo are cut by the canvas's edges
            // rather than drawing into the screen's reserved corners; its touch cell stays whole.
            Box(Modifier.size(gemUnits(BackRoom)).clipToBounds()) {
                RoundButton(
                    GemIcon.Back,
                    RoundSpec.VideoBack,
                    description = "back",
                    iconOffset = DpOffset(gemUnits(BackShiftX), gemUnits(BackShiftY)),
                    onClick = back,
                )
            }
            RoundButton(
                if (filled) GemIcon.ZoomOut else GemIcon.ZoomIn,
                RoundSpec.VideoZoom,
                Modifier.offset(gemUnits(at.zoomLeft), gemUnits(at.zoomTop)),
                description = if (filled) "fit the whole picture on the screen" else "fill the screen with the picture",
            ) {
                onTouch()
                onZoom()
            }
            val title = Modifier.offset(x = gemUnits(at.titleLeft), y = gemUnits(at.titleTop)).width(gemUnits(at.titleWidth))
            when {
                // The title hangs at the top of its slot and the line under it 14 units lower.
                item != null -> Box(title) {
                    RowText(item.title, GemType.PlayerTitle, palette.text, Modifier.hangFrom(0f, GemType.PlayerTitle))
                    val under = Modifier.hangFrom(SubtitleStep, GemType.PlayerLine)
                    when {
                        failed -> RowText("this video could not be played", GemType.PlayerLine, palette.text, under)
                        item.subtitle.isNotBlank() -> RowText(item.subtitle, GemType.PlayerLine, palette.text, under)
                    }
                }
                // Just after a play command the player has not reported its item yet: say nothing.
                // The line's own box starts 16 below and 9 in from where it is put.
                !starting -> EmptyLine("nothing is playing", title.offset(x = gemUnits(-9f), y = gemUnits(-16f)))
            }
            val skip = if (upright) RoundSpec.VideoSkipUpright else RoundSpec.VideoSkip
            RoundButton(
                GemIcon.Previous,
                skip,
                Modifier.offset(gemUnits(at.previousLeft), gemUnits(at.skipTop)),
                glowDelay = TransportGlowDelay,
                description = "previous video, or the start of this one",
            ) {
                onTouch()
                playback.previous()
            }
            RoundButton(
                if (ongoing) GemIcon.Pause else GemIcon.Play,
                RoundSpec.VideoPlay,
                Modifier.offset(gemUnits(at.playLeft), gemUnits(at.playTop)),
                glowDelay = TransportGlowDelay,
                description = if (ongoing) "pause" else "play",
            ) {
                onTouch()
                playback.playPause()
            }
            RoundButton(
                GemIcon.Next,
                skip,
                Modifier.offset(gemUnits(at.nextLeft), gemUnits(at.skipTop)),
                enabled = hasNext,
                glowDelay = TransportGlowDelay,
                description = if (hasNext) "next video" else "next video; this is the last one",
            ) {
                onTouch()
                playback.next()
            }
            ScrubLine(playback, onTouch, at.scrubWidth, Modifier.offset(x = gemUnits(at.scrubLeft), y = gemUnits(at.scrubTop)))
        }
        if (upright) {
            GemCanvas(480f, alignment = Alignment.TopCenter, fillHeight = true, content = canvas)
        } else {
            GemCanvas(272f, width = 480f, alignment = Alignment.Center, fillWidth = true, content = canvas)
        }
    }
}

/** The back button's clipped room: its whole halo fits to the right of and below the canvas's corner. */
private const val BackRoom = 120f

// The back button's drawn ring and icon move up and left in its 88-unit cell, so the corner of
// the room cuts them; the cell itself stays whole for the finger.
private const val BackShiftX = -10f
private const val BackShiftY = -12f

/** How far under the title its second line hangs, in units. */
private const val SubtitleStep = 14f

/**
 * The line along the bottom, [length] units long and 4 thick, with a round mark at the playing
 * position and the elapsed and remaining time under its ends. Its touch area is 40 units tall,
 * the line low in it: dragging along it moves through the video when let go, and tapping it
 * jumps there. While held, a soft glow gathers round the mark.
 */
@Composable
private fun ScrubLine(playback: Playback, onTouch: () -> Unit, length: Float, modifier: Modifier) {
    val palette = LocalPalette.current
    val position by playback.positionMs.collectAsState()
    val duration by playback.durationMs.collectAsState()
    var dragging by remember { mutableStateOf<Float?>(null) }
    // Where a drag was let go, shown until the player reports a position there, so the mark
    // does not jump back to the old place for a moment. A position tick from before the seek
    // landed is not enough; a seek that never lands lets go after a while.
    var landing by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(landing, position, duration) {
        val target = landing?.let { seekTarget(it, duration) } ?: return@LaunchedEffect
        if (seekLanded(position, target)) landing = null
    }
    LaunchedEffect(landing) {
        if (landing == null) return@LaunchedEffect
        delay(SeekLandingTimeoutMs)
        landing = null
    }
    val latestDuration by rememberUpdatedState(duration)
    val latestOnTouch by rememberUpdatedState(onTouch)
    val glow by animateFloatAsState(
        if (dragging != null) 1f else 0f,
        tween(GemMotion.frames(13), easing = LinearEasing),
        label = "scrub glow",
    )
    val held = dragging ?: landing
    val fraction = held ?: progressOf(position, duration)
    val shownPosition = held?.let { seekTarget(it, duration) } ?: position
    Column(modifier.width(gemUnits(length))) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(gemUnits(40f))
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        // With no known length there is nowhere to seek to.
                        onDragStart = {
                            landing = null
                            if (latestDuration > 0) dragging = (it.x / size.width).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            dragging?.let {
                                latestOnTouch()
                                landing = it
                                playback.seek(seekTarget(it, latestDuration))
                            }
                            dragging = null
                        },
                        onDragCancel = { dragging = null },
                    ) { change, _ ->
                        if (dragging == null) return@detectHorizontalDragGestures
                        change.consume()
                        dragging = (change.position.x / size.width).coerceIn(0f, 1f)
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures {
                        latestOnTouch()
                        if (latestDuration > 0) playback.seek(seekTarget(it.x / size.width, latestDuration))
                    }
                }
                .semantics {
                    contentDescription = "position in the video"
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                    if (duration > 0) {
                        setProgress { value ->
                            latestOnTouch()
                            playback.seek(seekTarget(value, duration))
                            true
                        }
                    }
                },
        ) {
            val unit = size.width / length
            val y = size.height * LineAt
            val mark = Offset(size.width * fraction, y)
            drawLine(palette.faint, Offset(0f, y), Offset(size.width, y), 4f * unit, StrokeCap.Butt)
            drawLine(palette.text, Offset(0f, y), mark, 4f * unit, StrokeCap.Butt)
            if (glow > 0f) {
                val radius = 12f * unit
                drawCircle(
                    Brush.radialGradient(listOf(palette.text.copy(alpha = 0.45f * glow), Color.Transparent), mark, radius),
                    radius,
                    mark,
                )
            }
            drawCircle(palette.text, 6f * unit, mark)
        }
        val faint = palette.text.copy(alpha = 0.6f)
        Row(Modifier.fillMaxWidth()) {
            RowText(formatTime(shownPosition), GemType.PlayerTime, faint, Modifier.weight(1f))
            RowText(formatRemaining(shownPosition, duration), GemType.PlayerTime.copy(textAlign = TextAlign.End), faint)
        }
    }
}
