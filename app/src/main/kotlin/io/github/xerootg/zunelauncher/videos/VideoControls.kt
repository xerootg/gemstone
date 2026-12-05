package io.github.xerootg.zunelauncher.videos

import io.github.xerootg.zunelauncher.ui.TypeRule
import io.github.xerootg.zunelauncher.ui.hangFrom
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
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
import io.github.xerootg.zunelauncher.media.Playable
import io.github.xerootg.zunelauncher.media.Playback
import io.github.xerootg.zunelauncher.motion.LocalBack
import io.github.xerootg.zunelauncher.motion.ZuneMotion
import io.github.xerootg.zunelauncher.music.EmptyLine
import io.github.xerootg.zunelauncher.ui.RowText
import io.github.xerootg.zunelauncher.music.formatRemaining
import io.github.xerootg.zunelauncher.music.formatTime
import io.github.xerootg.zunelauncher.music.progressOf
import io.github.xerootg.zunelauncher.music.seekTarget
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.RoundButton
import io.github.xerootg.zunelauncher.ui.RoundSpec
import io.github.xerootg.zunelauncher.ui.ZuneCanvas
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.zuneUnits
import io.github.xerootg.zunelauncher.ui.onCanvas
import kotlinx.coroutines.delay

/** The big transport buttons light a moment into the press, so a passing touch does not flash them. */
private const val TransportGlowDelay = 18

/**
 * The controls over the picture, laid out on a turned canvas 480 units wide that is fitted and
 * centred on the screen: back and the title at the top, previous, play or pause and next
 * across the middle, and the line with its times along the bottom. A scrim darkens the whole
 * screen behind them, heavier toward the bottom where the times sit. It is the theme's own
 * background, so in light mode the scrim is a light wash that keeps the theme's dark text
 * readable. [onTouch] is told of every button press and seek, including those made through
 * accessibility services, so the auto-hide can start its wait again. The big button shows
 * pause while [ongoing], since that is what a press will do; [failed] adds a line saying the
 * video could not be played.
 */
@Composable
fun VideoControls(
    playback: Playback,
    item: Playable?,
    starting: Boolean,
    ongoing: Boolean,
    failed: Boolean,
    hasNext: Boolean,
    onTouch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val back = LocalBack.current
    Box(
        modifier.fillMaxSize().drawBehind {
            val shade = palette.background
            drawRect(Brush.verticalGradient(listOf(shade.copy(alpha = 0.55f * 0.8f), shade.copy(alpha = 0.96f * 0.8f))))
        },
    ) {
        ZuneCanvas(272f, width = 480f, alignment = Alignment.Center) {
            RoundButton(ZuneIcon.Back, RoundSpec.VideoBack, Modifier.offset(zuneUnits(4f), zuneUnits(4f)), description = "back", onClick = back)
            val title = Modifier.offset(x = zuneUnits(96f), y = zuneUnits(22f)).width(zuneUnits(376f))
            when {
                // The title hangs at the top of its slot and the line under it one tight line lower.
                item != null -> Box(title) {
                    RowText(item.title, ZuneType.PlayerTitle, palette.text, Modifier.hangFrom(0f, ZuneType.PlayerTitle))
                    val under = Modifier.hangFrom(TypeRule.emUnits(ZuneType.PlayerTitle.fontSize.value), ZuneType.PlayerLine)
                    when {
                        failed -> RowText("this video could not be played", ZuneType.PlayerLine, palette.text, under)
                        item.subtitle.isNotBlank() -> RowText(item.subtitle, ZuneType.PlayerLine, palette.text, under)
                    }
                }
                // Just after a play command the player has not reported its item yet: say nothing.
                !starting -> EmptyLine("nothing is playing", Modifier.offset(x = zuneUnits(88f), y = zuneUnits(6f)))
            }
            RoundButton(
                ZuneIcon.Previous,
                RoundSpec.VideoSkip,
                Modifier.offset(zuneUnits(84f), zuneUnits(76f)),
                glowDelay = TransportGlowDelay,
                description = "previous video, or the start of this one",
            ) {
                onTouch()
                playback.previous()
            }
            RoundButton(
                if (ongoing) ZuneIcon.Pause else ZuneIcon.Play,
                RoundSpec.VideoPlay,
                Modifier.offset(zuneUnits(164f), zuneUnits(104f)),
                glowDelay = TransportGlowDelay,
                description = if (ongoing) "pause" else "play",
            ) {
                onTouch()
                playback.playPause()
            }
            RoundButton(
                ZuneIcon.Next,
                RoundSpec.VideoSkip,
                Modifier.offset(zuneUnits(316f), zuneUnits(76f)),
                enabled = hasNext,
                glowDelay = TransportGlowDelay,
                description = if (hasNext) "next video" else "next video; this is the last one",
            ) {
                onTouch()
                playback.next()
            }
            ScrubLine(playback, onTouch, Modifier.offset(x = zuneUnits(58f), y = zuneUnits(204f)))
        }
    }
}

/**
 * The line along the bottom, 4 units thick, with a round mark at the playing position and the
 * elapsed and remaining time under its ends. Its touch area is 40 units tall: dragging along it
 * moves through the video when let go, and tapping it jumps there. While held, a soft glow
 * gathers round the mark.
 */
@Composable
private fun ScrubLine(playback: Playback, onTouch: () -> Unit, modifier: Modifier) {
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
        tween(ZuneMotion.frames(13), easing = LinearEasing),
        label = "scrub glow",
    )
    val held = dragging ?: landing
    val fraction = held ?: progressOf(position, duration)
    val shownPosition = held?.let { seekTarget(it, duration) } ?: position
    Column(modifier.width(zuneUnits(364f))) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(zuneUnits(40f))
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
            val unit = size.width / 364f
            val y = size.height / 2f
            val mark = Offset(size.width * fraction, y)
            drawLine(palette.text.copy(alpha = 0.24f), Offset(0f, y), Offset(size.width, y), 4f * unit, StrokeCap.Butt)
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
            RowText(formatTime(shownPosition), ZuneType.PlayerTime, faint, Modifier.weight(1f))
            BasicText(
                formatRemaining(shownPosition, duration),
                style = ZuneType.PlayerTime.copy(color = faint, textAlign = TextAlign.End).onCanvas(),
                maxLines = 1,
            )
        }
    }
}
