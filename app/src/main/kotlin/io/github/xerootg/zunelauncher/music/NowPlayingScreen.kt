package io.github.xerootg.zunelauncher.music

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.util.lerp
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.PlayState
import io.github.xerootg.zunelauncher.media.Playable
import io.github.xerootg.zunelauncher.media.Playback
import io.github.xerootg.zunelauncher.media.RepeatMode
import io.github.xerootg.zunelauncher.motion.Away
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.LocalBack
import io.github.xerootg.zunelauncher.motion.Move
import io.github.xerootg.zunelauncher.motion.Moves
import io.github.xerootg.zunelauncher.motion.Settle
import io.github.xerootg.zunelauncher.motion.ZuneMotion
import io.github.xerootg.zunelauncher.motion.zuneMotion
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.RoundButton
import io.github.xerootg.zunelauncher.ui.RoundSpec
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.drawIcon
import io.github.xerootg.zunelauncher.ui.zuneUnits
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Every part arrives from behind. Going on to the song list the parts rush toward the viewer,
// the text drifting up and right and the back button up and left, while the title vanishes
// because the list's header grows out of it. Going back they fall away; the text keeps its
// opacity as it falls. Coming back from the song list they settle from in front.
private val TextMoves = Moves(
    enterForward = Move(Away(z = 300f), Settle.Standard),
    exitForward = Move(Away(x = 10f, y = -20f, z = -300f), Settle.Standard),
    enterBack = Move(Away(z = -300f), Settle.Standard),
    exitBack = Move(Away(z = 300f, fade = false), Settle.Standard),
)
private val ArtMoves = Moves(
    enterForward = Move(Away(z = 300f), Settle.Soft),
    exitForward = Move(Away(z = -300f), Settle.Standard),
    enterBack = Move(Away(z = -300f), Settle.Standard),
    exitBack = Move(Away(z = 300f), Settle.Soft),
)
private val BackMoves = Moves(
    enterForward = Move(Away(z = 300f), Settle.Soft),
    exitForward = Move(Away(x = -8f, y = -12f, z = -300f), Settle.Standard),
    enterBack = Move(Away(z = -300f), Settle.Standard),
    exitBack = Move(Away(z = 300f), Settle.Soft),
)
private val TitleMoves = Moves(
    enterForward = Move(Away(z = 300f), Settle.Soft),
    exitForward = Move.Vanish,
    enterBack = Move(Away(x = 24f, y = -100f, z = -400f), Settle.Standard),
    exitBack = Move(Away(z = 300f), Settle.Soft),
)

/** How far the art must be dragged, as a share of the screen, before letting go skips. */
private const val SkipDrag = 0.25f

/**
 * Now playing: artist and album at the top, the cover with the progress line under it, the
 * song title with the next few songs, and shuffle and repeat at the bottom. Tapping the cover
 * plays or pauses, swiping it skips, dragging along the progress line seeks, and tapping the
 * title opens the song list.
 */
@Composable
fun NowPlayingScreen(app: ZuneApp, open: (Screen, HeroOrigin?) -> Unit) {
    val playback = app.playback
    val current by playback.current.collectAsState()
    val queue by playback.queue.collectAsState()
    val index by playback.currentIndex.collectAsState()
    val state by playback.state.collectAsState()
    val repeat by playback.repeat.collectAsState()
    val shuffle by playback.shuffle.collectAsState()
    val back = LocalBack.current
    val palette = LocalPalette.current

    Box(Modifier.fillMaxSize().statusBarsPadding()) {
        RoundButton(
            ZuneIcon.Back,
            RoundSpec.Back,
            Modifier.offset(zuneUnits(4f), zuneUnits(4f)).zuneMotion(BackMoves),
            description = "back",
            onClick = back,
        )
        PlayStateMark(state, Modifier.offset(x = zuneUnits(219f), y = zuneUnits(2f)).size(zuneUnits(16f)))
        val item = current
        if (item == null) {
            EmptyLine("nothing is playing", Modifier.offset(y = zuneUnits(88f)).zuneMotion(TextMoves))
            return@Box
        }
        Column(Modifier.offset(x = zuneUnits(16f), y = zuneUnits(88f)).width(zuneUnits(256f)).zuneMotion(TextMoves)) {
            RowText(item.subtitle, ZuneType.Big.copy(fontWeight = FontWeight.Bold), palette.text, Modifier.height(zuneUnits(44f)))
            RowText(item.album.orEmpty(), ZuneType.Big, palette.text)
        }
        ArtStrip(playback, queue, index, repeat, Modifier.offset(y = zuneUnits(160f)).zuneMotion(ArtMoves))
        Progress(playback, state == PlayState.Playing, Modifier.offset(x = zuneUnits(16f), y = zuneUnits(318f)).zuneMotion(ArtMoves))
        val title = rememberPlace()
        TitleBlock(
            item,
            upNext(queue, index),
            title,
            Modifier.offset(x = zuneUnits(16f), y = zuneUnits(350f)).zuneMotion(TitleMoves),
        ) { open(Screen.NowPlayingList, HeroOrigin("now-playing-title", title.rect)) }
        Row(Modifier.offset(y = zuneUnits(424f)).zuneMotion(TextMoves)) {
            RoundButton(
                ZuneIcon.Shuffle,
                RoundSpec.Control,
                iconAlpha = if (shuffle) 1f else 0.25f,
                ringAlpha = 0.6f,
                description = if (shuffle) "shuffle is on" else "shuffle is off",
            ) { playback.setShuffle(!shuffle) }
            Spacer(Modifier.width(zuneUnits(40f)))
            RoundButton(
                ZuneIcon.Repeat,
                RoundSpec.Control,
                iconAlpha = if (repeat == RepeatMode.Off) 0.25f else 1f,
                ringAlpha = 0.6f,
                badge = if (repeat == RepeatMode.One) "1" else null,
                description = when (repeat) {
                    RepeatMode.Off -> "repeat is off"
                    RepeatMode.All -> "repeating the queue"
                    RepeatMode.One -> "repeating this song"
                },
            ) { playback.setRepeat(nextRepeat(repeat)) }
        }
    }
}

/** The small play or pause mark in the top right corner. */
@Composable
private fun PlayStateMark(state: PlayState, modifier: Modifier) {
    val palette = LocalPalette.current
    val icon = when (state) {
        PlayState.Playing, PlayState.Buffering -> ZuneIcon.Play
        PlayState.Paused -> ZuneIcon.Pause
        PlayState.Idle, PlayState.Ended -> return
    }
    Canvas(modifier) {
        // The icon glyphs are drawn small inside a ring's box; give them a box that fills this mark.
        val box = size.width * 2.9f
        translate((size.width - box) / 2f, (size.height - box) / 2f) { drawIcon(icon, palette.text, box) }
    }
}

/**
 * The cover, with the previous and next covers a screen's width to either side. A track change
 * slides the strip one width; dragging it and letting go past a quarter of the screen skips.
 */
@Composable
private fun ArtStrip(playback: Playback, queue: List<Playable>, index: Int, repeat: RepeatMode, modifier: Modifier) {
    val slide = remember { Animatable(0f) }
    var shown by remember { mutableIntStateOf(index) }
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(Triple(index, queue.size, repeat))

    LaunchedEffect(index) {
        if (index == shown) return@LaunchedEffect
        val direction = stripDirection(shown, index)
        val draggedThere = slide.value == -direction.toFloat()
        shown = index
        if (draggedThere || direction == 0) {
            slide.snapTo(0f)
        } else {
            // The new cover starts a width away, on the side it is coming from.
            slide.snapTo(direction.toFloat())
            slide.animateTo(0f, tween(ZuneMotion.frames(19), easing = LinearEasing))
        }
    }

    BoxWithConstraints(modifier.fillMaxWidth().height(zuneUnits(168f))) {
        val widthPx = constraints.maxWidth.toFloat()
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val (now, size, mode) = latest
                            val direction = when {
                                slide.value < -SkipDrag -> 1
                                slide.value > SkipDrag -> -1
                                else -> 0
                            }
                            val target = skipTarget(direction, now, size, mode)
                            scope.launch {
                                if (target == null) {
                                    slide.animateTo(0f, tween(ZuneMotion.frames(19), easing = Settle.Soft))
                                    return@launch
                                }
                                slide.animateTo(-direction.toFloat(), tween(ZuneMotion.frames(10), easing = LinearEasing))
                                playback.skipTo(target)
                                // If the player never moves, do not leave the strip stranded.
                                delay(ZuneMotion.frames(30).toLong())
                                if (shown == now) slide.animateTo(0f, tween(ZuneMotion.frames(19), easing = Settle.Soft))
                            }
                        },
                        onDragCancel = { scope.launch { slide.animateTo(0f) } },
                    ) { change, delta ->
                        change.consume()
                        scope.launch { slide.snapTo((slide.value + delta / size.width).coerceIn(-1f, 1f)) }
                    }
                }
                .clickable(remember { MutableInteractionSource() }, indication = null) { playback.playPause() },
        ) {
            for (k in shown - 1..shown + 1) {
                val item = queue.getOrNull(k) ?: continue
                AlbumArt(
                    item.artwork,
                    zuneUnits(168f),
                    Modifier
                        .offset(x = zuneUnits(16f))
                        .graphicsLayer { translationX = (k - shown + slide.value) * widthPx },
                )
            }
        }
    }
}

/**
 * The progress line under the cover, with elapsed time at its left and time left at its right.
 * The filled part dims while nothing plays. Dragging along it, or tapping it, seeks.
 */
@Composable
private fun Progress(playback: Playback, playing: Boolean, modifier: Modifier) {
    val palette = LocalPalette.current
    val position by playback.positionMs.collectAsState()
    val duration by playback.durationMs.collectAsState()
    var dragging by remember { mutableStateOf<Float?>(null) }
    val latestDuration by rememberUpdatedState(duration)
    val active = playing || dragging != null
    val fill by animateFloatAsState(
        if (active) 1f else 0.4f,
        tween(ZuneMotion.frames(if (active) 28 else 20), easing = LinearEasing),
        label = "progress fill",
    )
    val shownPosition = dragging?.let { seekTarget(it, duration) } ?: position
    val fraction = dragging ?: progressOf(position, duration)
    Box(modifier.width(zuneUnits(168f)).height(zuneUnits(30f))) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(zuneUnits(24f))
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragging = (it.x / size.width).coerceIn(0f, 1f) },
                        onDragEnd = {
                            dragging?.let { playback.seek(seekTarget(it, latestDuration)) }
                            dragging = null
                        },
                        onDragCancel = { dragging = null },
                    ) { change, _ ->
                        change.consume()
                        dragging = (change.position.x / size.width).coerceIn(0f, 1f)
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures { playback.seek(seekTarget(it.x / size.width, latestDuration)) }
                },
        ) {
            val y = size.height / 2f
            val thickness = size.width * 2f / 168f
            drawLine(palette.text.copy(alpha = 0.24f), Offset(0f, y), Offset(size.width, y), thickness, StrokeCap.Butt)
            drawLine(palette.text.copy(alpha = fill), Offset(0f, y), Offset(size.width * fraction, y), thickness, StrokeCap.Butt)
        }
        Row(Modifier.fillMaxWidth().padding(top = zuneUnits(14f))) {
            RowText(formatTime(shownPosition), ZuneType.Line, palette.text, Modifier.weight(1f))
            BasicText(
                formatRemaining(shownPosition, duration),
                style = ZuneType.Line.copy(color = palette.text, textAlign = TextAlign.End),
                maxLines = 1,
            )
        }
    }
}

/**
 * The song title and, indented under it, the next few songs. A press lights the title and
 * brings the small lines up to full; a tap opens the song list.
 */
@Composable
private fun TitleBlock(item: Playable, next: List<Playable>, place: Place, modifier: Modifier, onOpen: () -> Unit) {
    val palette = LocalPalette.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val glow by animateFloatAsState(
        if (pressed) 1f else 0f,
        if (pressed) snap() else tween(ZuneMotion.frames(7), easing = LinearEasing),
        label = "title glow",
    )
    Column(modifier.width(zuneUnits(256f)).clickable(source, indication = null, onClick = onOpen)) {
        RowText(item.title, ZuneType.Song, palette.text, Modifier.trackPlace(place), glow)
        for (song in next) {
            RowText(
                song.title,
                ZuneType.UpNext,
                palette.text.copy(alpha = lerp(0.5f, 1f, glow)),
                Modifier.padding(start = zuneUnits(40f)),
            )
        }
    }
}
