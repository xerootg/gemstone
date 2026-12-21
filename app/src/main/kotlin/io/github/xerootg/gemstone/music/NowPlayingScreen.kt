package io.github.xerootg.gemstone.music

import io.github.xerootg.gemstone.ui.baselineAt
import io.github.xerootg.gemstone.ui.hangFrom
import io.github.xerootg.gemstone.ui.RowText
import io.github.xerootg.gemstone.ui.TypeText
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import io.github.xerootg.gemstone.ui.LocalFirmwareChrome
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.util.lerp
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.audiodev.AudioDeviceMark
import io.github.xerootg.gemstone.audiodev.AudioDevices
import io.github.xerootg.gemstone.audiodev.AudioNoiseToggle
import io.github.xerootg.gemstone.audiodev.rememberAudioNoiseBlocked
import io.github.xerootg.gemstone.audiodev.rememberAudioNoiseModeName
import io.github.xerootg.gemstone.earbuds.Earbuds
import io.github.xerootg.gemstone.earbuds.rememberNoiseToggle
import io.github.xerootg.gemstone.media.CombinedSource
import io.github.xerootg.gemstone.media.PlayState
import io.github.xerootg.gemstone.media.Playable
import io.github.xerootg.gemstone.media.Playback
import io.github.xerootg.gemstone.media.PlaybackRules
import io.github.xerootg.gemstone.media.RepeatMode
import io.github.xerootg.gemstone.media.SleepState
import io.github.xerootg.gemstone.media.SleepTimer
import io.github.xerootg.gemstone.motion.Accel
import io.github.xerootg.gemstone.motion.Away
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.motion.LocalBack
import io.github.xerootg.gemstone.motion.LocalTransition
import io.github.xerootg.gemstone.motion.Move
import io.github.xerootg.gemstone.motion.Moves
import io.github.xerootg.gemstone.motion.Settle
import io.github.xerootg.gemstone.motion.GemMotion
import io.github.xerootg.gemstone.motion.GemRelease
import io.github.xerootg.gemstone.motion.watchHeld
import io.github.xerootg.gemstone.motion.gemMotion
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.RoundButton
import io.github.xerootg.gemstone.ui.RoundSpec
import io.github.xerootg.gemstone.ui.GemCanvas
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.ReasonLine
import io.github.xerootg.gemstone.ui.reasonReach
import io.github.xerootg.gemstone.ui.Shaded
import io.github.xerootg.gemstone.ui.WrapScrollText
import io.github.xerootg.gemstone.ui.WrapLines
import io.github.xerootg.gemstone.ui.PressHold
import io.github.xerootg.gemstone.ui.rememberPressGlow
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.rememberWrapLines
import io.github.xerootg.gemstone.ui.gemFlingSpeed
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.Status
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Every part arrives from behind. Going on to the song list the parts rush toward the viewer,
// the text drifting up and right and the back button up and left, while the title vanishes
// because the list's header grows out of it. Going back they fall away; the text keeps its
// opacity as it falls. Coming back from the song list they settle from in front, the text and
// the back button starting a little above their places so they land slightly downward.
internal val TextMoves = Moves(
    enterForward = Move(Away(z = 300f), Settle.Standard),
    exitForward = Move(Away(x = 10f, y = -20f, z = -300f), Settle.Standard),
    enterBack = Move(Away(y = -10f, z = -300f), Settle.Standard),
    exitBack = Move(Away(z = 300f, opacity = 1f), Settle.Standard),
)
private val ArtMoves = Moves(
    enterForward = Move(Away(z = 300f), Settle.Soft),
    exitForward = Move(Away(z = -300f), Settle.Standard),
    enterBack = Move(Away(z = -300f), Settle.Standard),
    exitBack = Move(Away(z = 300f), Settle.Soft),
)
internal val BackMoves = Moves(
    enterForward = Move(Away(z = 300f), Settle.Soft),
    exitForward = Move(Away(x = -8f, y = -12f, z = -300f), Settle.Standard),
    enterBack = Move(Away(y = -8f, z = -300f), Settle.Soft),
    exitBack = Move(Away(z = 300f), Settle.Soft),
)
private val TitleMoves = Moves(
    enterForward = Move(Away(z = 300f), Settle.Soft),
    exitForward = Move.Vanish,
    enterBack = Move(Away(x = 24f, y = -100f, z = -400f), Settle.Standard),
    exitBack = Move(Away(z = 300f), Settle.Soft),
)
// The artist's picture behind the page arrives and leaves in depth with the rest, but going on
// to the song list it only fades, holding back at first so the page is gone before it is.
private val BackdropMoves = Moves(
    enterForward = Move(Away(z = 300f), Settle.Standard),
    exitForward = Move(Away(), Accel.Firm),
    enterBack = Move(Away(z = -300f), Settle.Standard),
    exitBack = Move(Away(z = 300f), Settle.Soft),
)

// Noise control, across from the back button, moves as the back button does, mirrored: going
// on to the song list it drifts up and out toward its own corner.
private val ToggleMoves = Moves(
    enterForward = BackMoves.enterForward,
    exitForward = Move(Away(x = 8f, y = -12f, z = -300f), Settle.Standard),
    enterBack = BackMoves.enterBack,
    exitBack = BackMoves.exitBack,
)

// Why shuffle and repeat are greyed over a queue of books or episodes, and how to have them back.
internal const val SpokenOrderLine = "books and podcasts play in order; queue songs to shuffle or repeat"

// The fixed words first, so a long title is what the reason's two lines cut short.
internal fun passedOverLine(title: String) = if (title.isBlank()) "a song cannot be played right now" else "cannot be played right now: $title"

/**
 * Now playing: artist and album at the top, the cover with the progress line under it, the
 * song title with the next few songs, and shuffle, repeat and the song's rating at the bottom,
 * over the artist's picture, dimmed, where their source has one.
 * Tapping the cover brings up the transport (play or pause, skip, volume), swiping it skips,
 * dragging along the progress line seeks, and tapping the title opens the song list. When the
 * owner chose so in settings, previous, play and next also stand in a row above shuffle and
 * repeat all the time.
 *
 * Every part has its place on a canvas 488 units tall, from the back button down to shuffle and
 * repeat, or 568 with the row. On a taller screen the controls go to the foot of the screen and
 * the rest of the spare height is shared out above and below the block from the artist to the
 * up-next lines ([nowPlayingPlaces]); a screen with no height to spare shrinks the canvas to fit.
 */
@Composable
fun NowPlayingScreen(app: GemApp, open: (Screen, HeroOrigin?) -> Unit) {
    val playback = app.playback
    val current by playback.current.collectAsState()
    val departing = LocalTransition.current.departing

    var transport by remember { mutableStateOf(false) }
    // Goes up with every press on the transport, so the wait before it hides starts again.
    var touches by remember { mutableIntStateOf(0) }
    // Whether a finger is anywhere on the screen, so the transport stays while one is held.
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(transport, touches, held) {
        if (transportHidesItself(transport, held)) {
            delay(TransportHideMs)
            transport = false
        }
    }
    LaunchedEffect(departing, current == null) { if (departing || current == null) transport = false }
    // The heart needs the ratings; read them if nothing has yet, and try again with each new
    // song should the last read have failed. Once read this costs nothing.
    LaunchedEffect(current?.id) { app.library.loadRatings(again = false) }
    BackHandler(enabled = transport && !departing) { transport = false }
    val shade = animateFloatAsState(
        if (transport) 1f else 0f,
        tween(GemMotion.Overlay, easing = Settle.Standard),
        label = "transport",
    )
    // Read through a derived state, so each frame of the fade redraws only the overlay's layer.
    val present by remember { derivedStateOf { transport || shade.value > 0f } }

    val actions = rememberMusicActions(app, open)
    Box(Modifier.fillMaxSize().pointerInput(Unit) { watchHeld { held = it } }) {
        ArtistBackdrop(rememberArtistPicture(app, current), Modifier.gemMotion(BackdropMoves))
        NowPlayingPage(playback, app.library, actions, app.ratingSaver, app.earbuds, app.audioDevices, app.sleepTimer, app.prefs.transportAlways, app.prefs.spokenSpeed, { speed ->
            app.prefs.chooseSpokenSpeed(speed)
            playback.setSpokenSpeed(speed)
        }, open) { transport = true }
        val item = current
        if (present && item != null) {
            TransportOverlay(
                playback,
                item,
                onTouch = { touches++ },
                onDismiss = { transport = false },
                modifier = Modifier.graphicsLayer { alpha = shade.value },
            )
            // While it fades out, a tap lands on nothing rather than on a button that is going.
            if (!transport) Box(Modifier.fillMaxSize().pointerInput(Unit) { swallowTouches() })
        }
    }
}

/** Takes every touch that reaches it, so nothing under it hears them. */
private suspend fun PointerInputScope.swallowTouches() {
    awaitPointerEventScope {
        while (true) awaitPointerEvent().changes.forEach { it.consume() }
    }
}

/**
 * The page itself, under the transport; [showTransport] is called when the cover is tapped.
 * With [transportAlways] it carries the row of previous, play and next. While spoken word plays,
 * the rating's cell beside shuffle and repeat holds the listening speed, [spokenSpeed], which a
 * tap moves on through [setSpokenSpeed]. The artist's name and the song's title light on a press
 * and open the song's menu through [actions] when held; a tap on the name opens the artist's page.
 */
@Composable
private fun NowPlayingPage(
    playback: Playback,
    library: CombinedSource,
    actions: MusicActions,
    saver: RatingSaver,
    earbuds: Earbuds,
    audioDevices: AudioDevices,
    sleepTimer: SleepTimer,
    transportAlways: Boolean,
    spokenSpeed: Float,
    setSpokenSpeed: (Float) -> Unit,
    open: (Screen, HeroOrigin?) -> Unit,
    showTransport: () -> Unit,
) {
    val current by playback.current.collectAsState()
    val queue by playback.queue.collectAsState()
    val index by playback.currentIndex.collectAsState()
    val upNext by playback.upNext.collectAsState()
    val state by playback.state.collectAsState()
    val repeat by playback.repeat.collectAsState()
    val shuffle by playback.shuffle.collectAsState()
    val starting by playback.starting.collectAsState()
    val ratings by library.ratings.collectAsState()
    val notice by saver.notice.collectAsState()
    val passedOver by playback.passedOver.collectAsState()
    val back = LocalBack.current
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    val leaving by rememberUpdatedState(LocalTransition.current.departing)
    val shownId by rememberUpdatedState(current?.id)
    // Said for a moment in the reason line when a tap on the artist finds no page to open.
    var artistLine by remember { mutableStateOf<String?>(null) }
    var findingArtist by remember { mutableStateOf(false) }
    LaunchedEffect(artistLine) {
        if (artistLine == null) return@LaunchedEffect
        delay(ArtistLineMs)
        artistLine = null
    }
    LaunchedEffect(current?.id) { artistLine = null }
    GemCanvas(nowPlayingHeight(transportAlways), fillHeight = true) {
        // The block from the artist to the up-next lines moves down by the top share of the
        // spare height; the controls move down by both shares, to the foot of the screen.
        val places = nowPlayingPlaces(spareHeight, transportAlways)
        val top = places.blockShift
        // The back button rests in front of the page, drawn larger and pushed up and out toward
        // the corner, so the top of its ring is cut by the top of the canvas; it never draws up
        // into the status bar. Its touch cell stays whole at 4, 4.
        Box(Modifier.size(gemUnits(272f), gemUnits(BackRoom)).clipToBounds()) {
            RoundButton(
                GemIcon.Back,
                RoundSpec.Back,
                Modifier.offset(gemUnits(4f), gemUnits(4f)).gemMotion(BackMoves),
                description = "back",
                iconOffset = DpOffset(gemUnits(BackShiftX), gemUnits(BackShiftY)),
                onClick = back,
            )
        }
        PlayStateMark(state, Modifier.offset(x = gemUnits(MarkLeft), y = gemUnits(MarkTop)).size(gemUnits(MarkWidth), gemUnits(MarkHeight)))
        // The strip's last place, after the play mark, holds the active audio device's battery while connected.
        AudioDeviceMark(audioDevices, earbuds, Modifier.offset(x = gemUnits(237f), y = gemUnits(2f)).size(gemUnits(22f), gemUnits(16f)))
        // The corner control stands under the strip's right end, on the rating's column, in the
        // corner the back button leaves free across from it: above a one-line artist's name, and
        // clear of the cover, the title and the controls, whose touches it never takes. With a set
        // that has noise control connected it is noise control: a tap moves to the next mode, a
        // hold opens the playback page. Otherwise it is the sleep timer's moon, which opens the
        // page with a tap. Either way it carries the timer's minutes left while one is set. Why
        // noise control is greyed is said in the reason line over the controls, so the top keeps
        // to the button and the strip.
        val noise = rememberNoiseToggle(earbuds)
        val noiseBlocked = rememberAudioNoiseBlocked(audioDevices, earbuds, noise)
        val sleep by sleepTimer.state.collectAsState()
        val sleepBadge = rememberSleepBadge(sleepTimer, sleep)
        val openPlayback = { open(Screen.Playback, null) }
        val corner = Modifier.offset(x = gemUnits(ToggleLeft), y = gemUnits(ToggleTop)).gemMotion(ToggleMoves)
        AudioNoiseToggle(audioDevices, earbuds, noise, corner, badge = sleepBadge, onHold = openPlayback) {
            RoundButton(
                GemIcon.Sleep,
                RoundSpec.Control,
                corner,
                iconAlpha = if (sleep == SleepState.Off) 0.25f else 1f,
                ringAlpha = 0.6f,
                badge = sleepBadge,
                description = "playback settings; " + sleepStateWords(sleep, sleepTimer.leftMs()),
                onClick = openPlayback,
            )
        }
        // A change of mode, from the control or the earbuds' own stems, is said in words for a
        // moment in the reason line, so the icon never has to be read alone.
        val modeName = rememberAudioNoiseModeName(audioDevices, earbuds, noise)
        var modeLine by remember { mutableStateOf<String?>(null) }
        var lastMode by remember { mutableStateOf(modeName) }
        LaunchedEffect(modeName) {
            val before = lastMode
            lastMode = modeName
            // Cleared first, so a set that goes quiet while a name shows never leaves it stuck there.
            modeLine = null
            if (modeName == null || before == null || before == modeName) return@LaunchedEffect
            try {
                modeLine = modeName
                delay(ModeLineMs)
            } finally {
                modeLine = null
            }
        }
        val item = current
        if (item == null) {
            // Just after a play command the player has not reported its item yet: say nothing.
            // The line's own box starts 16 below where it is put, and 9 in.
            if (!starting) Status("nothing is playing", Modifier.offset(x = gemUnits(7f), y = gemUnits(72f + top)).gemMotion(TextMoves))
            return@GemCanvas
        }
        // The artist's name wraps to a second line and then scrolls; the album's line keeps its
        // place clear of the cover and the name stands directly above it (see [topLines]).
        // A two-line name grows up toward the corner control; where it would reach it, its first
        // line wraps short of the control's column instead, and the second keeps the whole width.
        // The corner always holds a control (noise control or the sleep timer's moon), so the name
        // makes that room whatever is connected, and never wraps again as a set comes or goes.
        val wide = rememberWrapLines(item.subtitle, GemType.BigHeavy, gemUnits(256f), maxLines = 2)
        val short = artistMeetsToggle(wide.lines.size, top, ToggleBottom)
        val firstRoom = if (short) ArtistShortEnd - 16f else 256f
        val artist = if (short) rememberWrapLines(item.subtitle, GemType.BigHeavy, gemUnits(256f), maxLines = 2, firstWidth = gemUnits(firstRoom)) else wide
        val lines = topLines(artist.lines.size)
        val artistPlace = rememberPlace()
        Box(Modifier.offset(x = gemUnits(16f), y = gemUnits(ArtistTop + top)).width(gemUnits(256f)).gemMotion(TextMoves)) {
            // A book's author or a podcast has no artist page, so only the hold acts on them.
            val openArtist = if (item.spoken) null else {
                {
                    if (!findingArtist) {
                        findingArtist = true
                        scope.launch {
                            try {
                                // Only the song's own source can hold its artist, so only it is asked.
                                val found = withContext(Dispatchers.Default) { artistFor(item, library.artistsIn(item.id.source)) }
                                when {
                                    // A slow answer after back was pressed opens nothing on a page that is going.
                                    leaving -> Unit
                                    // Nor does it say anything over a song that has come up since.
                                    found == null -> if (shownId == item.id) artistLine = NoArtistPageLine
                                    else -> open(Screen.MusicArtist(found), HeroOrigin(found.id.encoded, artistPlace.rect))
                                }
                            } finally {
                                findingArtist = false
                            }
                        }
                    }
                }
            }
            ArtistName(
                artist,
                item.subtitle,
                lines.artistBaselines.first(),
                firstRoom,
                onTap = openArtist,
                onHold = { actions.songMenu(item) },
                firstLine = Modifier.trackPlace(artistPlace),
            )
            RowText(item.album.orEmpty(), GemType.Big.copy(shadow = Shaded), palette.text, Modifier.baselineAt(lines.albumBaseline))
        }
        ArtStrip(playback, queue, index, repeat, showTransport, Modifier.offset(y = gemUnits(160f + top)).gemMotion(ArtMoves))
        // Starts where the cover ends, so its touch area reaches only downward and never takes
        // a tap or a swipe meant for the cover.
        Progress(playback, state == PlayState.Playing, Modifier.offset(x = gemUnits(16f), y = gemUnits(328f + top)).gemMotion(ArtMoves))
        // Read after the ratings, which take a new value whenever this answer may change, so a
        // sign-in or sign-out while the page is up shows at once.
        val unratable = remember(ratings, item.id) { library.unratable(item.id) }
        // Spoken word plays in order and once, so shuffle and repeat stay greyed over a queue of it.
        val spokenQueue = PlaybackRules.isSpokenQueue(queue)
        // The reason line, over the row: a tap on the artist that found no page says so for a
        // moment, as does a rating that was not saved, whichever song it was set on. A song just
        // passed over because it could not be played says so while the one after it plays.
        // Greyed noise control says why while it is greyed, and a song that cannot be rated says
        // why for as long as it plays. A book or episode shows the speed in the heart's cell, so
        // it has no rating to explain; over a queue of them the line says instead why shuffle and
        // repeat are greyed. It hangs from the left over the group of controls, its last
        // baseline a unit above their topmost rings, ending above the heart's ring; a longer
        // reason wraps upward onto a second line rather than shrinking ([NowPlayingReason]).
        val why = when {
            spokenQueue -> SpokenOrderLine
            item.spoken -> null
            else -> unratable?.let(::unratableLine)
        }
        val reason = artistLine ?: notice?.line ?: passedOver?.let(::passedOverLine) ?: modeLine ?: noiseBlocked ?: why
        val title = rememberPlace()
        TitleBlock(
            item,
            upNext,
            title,
            Modifier.offset(x = gemUnits(16f), y = gemUnits(TitleTop + top)).gemMotion(TitleMoves),
            clear = upNextClear(upNext.size, reason, places),
            onHold = { actions.songMenu(item) },
        ) { open(Screen.NowPlayingList, HeroOrigin("now-playing-title", title.rect)) }
        reason?.let { NowPlayingReason(it, places, Modifier.gemMotion(TextMoves)) }
        // It moves with shuffle and repeat, as one group with them.
        places.transportTop?.let { TransportRow(playback, Modifier.offset(x = gemUnits(TransportRowLeft), y = gemUnits(it)).gemMotion(TextMoves)) }
        // Shuffle, repeat and the rating stand on the three columns ([ControlColumns]). A book
        // or episode keeps no rating here, so its third cell holds the listening speed instead.
        val cell = RoundSpec.Control.cellWidth
        val between = Modifier.width(gemUnits(ControlColumns[1] - ControlColumns[0] - cell))
        Row(Modifier.offset(x = gemUnits(ControlColumns[0] - cell / 2f), y = gemUnits(places.controlsTop)).gemMotion(TextMoves)) {
            RoundButton(
                GemIcon.Shuffle,
                RoundSpec.Control,
                enabled = !spokenQueue,
                iconAlpha = if (shuffle) 1f else 0.25f,
                ringAlpha = 0.6f,
                description = if (shuffle) "shuffle is on" else "shuffle is off",
            ) { playback.setShuffle(!shuffle) }
            Spacer(between)
            RoundButton(
                GemIcon.Repeat,
                RoundSpec.Control,
                enabled = !spokenQueue,
                iconAlpha = if (repeat == RepeatMode.Off) 0.25f else 1f,
                ringAlpha = 0.6f,
                badge = if (repeat == RepeatMode.One) "1" else null,
                description = when (repeat) {
                    RepeatMode.Off -> "repeat is off"
                    RepeatMode.All -> "repeating the queue"
                    RepeatMode.One -> "repeating this song"
                },
            ) { playback.setRepeat(nextRepeat(repeat)) }
            Spacer(between)
            if (item.spoken) {
                RoundButton(
                    null,
                    RoundSpec.Control,
                    ringAlpha = 0.6f,
                    caption = speedLabel(spokenSpeed),
                    description = "playing at ${speedLabel(spokenSpeed)} speed; tap for ${speedLabel(nextSpeed(spokenSpeed))}",
                ) { setSpokenSpeed(nextSpeed(spokenSpeed)) }
            } else {
                RatingButton(saver, library.ratings, item.id, unratable)
            }
        }
    }
}

/**
 * The reason line over the group of controls laid out at [places]: hung from the left, its last
 * baseline a unit above the group's topmost rings ([reasonBaselineOf]), and ending above the
 * heart's ring. [modifier] moves the words themselves, as the page's motion does. A screen reader
 * says it as it appears, since focus stays where it was.
 */
@Composable
internal fun NowPlayingReason(line: String, places: NowPlayingPlaces, modifier: Modifier = Modifier) {
    ReasonLine(
        line,
        baseline = 0f,
        modifier = Modifier.offset(x = gemUnits(16f), y = gemUnits(reasonBaselineOf(places)))
            .width(gemUnits(ReasonLineEnd - 16f))
            .semantics { liveRegion = LiveRegionMode.Polite },
        inner = modifier,
    )
}

/**
 * How many of [count] up-next lines stand clear of [reason] over the controls laid out at
 * [places]: those the reason's tallest marks would reach step aside ([upNextClearOf]).
 */
@Composable
internal fun upNextClear(count: Int, reason: String?, places: NowPlayingPlaces): Int {
    val reasonTop = reason?.let { reasonBaselineOf(places) - reasonReach(it, ReasonLineEnd - 16f) - TitleTop - places.blockShift }
    return upNextClearOf(count, reasonTop)
}

/**
 * Where the reason's last baseline stands on the canvas: a unit above the rings of the topmost
 * row of controls, so it sits over the always-shown row of previous, play and next when there is
 * one, and over shuffle and repeat otherwise. Between the two rows there is no room for it.
 */
internal fun reasonBaselineOf(places: NowPlayingPlaces): Float =
    places.transportTop?.let { it + aUnitAboveRing(RoundSpec.NowPlayingPlay) } ?: (places.controlsTop + aUnitAboveRing(RoundSpec.Control))

/** How far below the top of a row of [spec] buttons a line stands a unit above their rings. */
internal fun aUnitAboveRing(spec: RoundSpec) = (spec.cellHeight - spec.ring) / 2 - 1f

// Where the song title's block starts, in units from the canvas top, before the spare height moves it.
private const val TitleTop = 350f

/**
 * Where the line over the controls ends, in units from the left: at the right side of the
 * heart's ring, which stands on the last control column.
 */
internal val ReasonLineEnd = ControlColumns[2] + RoundSpec.Control.ring * RoundSpec.Control.look.ringAt / 2f

// The back button's room at the top of the canvas, and how far its drawn button moves off the
// middle of its cell to rest in front of the page.
private const val BackRoom = 120f
private const val BackShiftX = -10.2f
private const val BackShiftY = -21.8f

// Where noise control's button stands, in units: its cell centred on the rating's column, so it
// ends 4 short of the right edge, and starting 2 below the status strip.
private val ToggleLeft = ControlColumns[2] - RoundSpec.Control.cellWidth / 2f
private const val ToggleTop = 20f

// How long the artist's name and the song title take to go out after a press, in frames, and how
// long the line saying the artist has no page stays.
private const val ArtistGlowOut = 8
private const val TitleGlowOut = 7

// How long an up-next line takes to step aside for the reason line, or back, in frames.
private const val UpNextFade = 8
private const val ArtistLineMs = 4000L

// How long the name of a mode just changed to stays in the reason line.
private const val ModeLineMs = 2500L

// Where the halo noise control lights on press ends below, and where an artist's first line that
// has to keep clear of it ends, 4 short of that halo's left side, in units.
private val ToggleBottom = ToggleTop + (RoundSpec.Control.cellHeight + RoundSpec.Control.halo) / 2f
internal val ArtistShortEnd = ControlColumns[2] - RoundSpec.Control.halo / 2f - 4f

// The play state mark's box in the top right corner, in units.
private const val MarkLeft = 218f
private const val MarkTop = 4f
private const val MarkWidth = 10f
private const val MarkHeight = 14f

/**
 * The small play or pause mark in the top right corner, drawn at its own small size rather than
 * as a scaled button icon: a triangle 5 wide and 10 tall, or two bars 2 wide and 8 tall.
 */
@Composable
private fun PlayStateMark(state: PlayState, modifier: Modifier) {
    val palette = LocalPalette.current
    val playing = when (state) {
        PlayState.Playing, PlayState.Buffering -> true
        PlayState.Paused -> false
        PlayState.Idle, PlayState.Ended -> return
    }
    Canvas(modifier) {
        val u = size.width / MarkWidth
        val mark = Path().apply {
            if (playing) {
                moveTo(3f * u, 2.55f * u)
                lineTo(8.2f * u, 7.7f * u)
                lineTo(3f * u, 12.85f * u)
                close()
            } else {
                addRect(Rect(2f * u, 4f * u, 4f * u, 12f * u))
                addRect(Rect(6f * u, 4f * u, 8f * u, 12f * u))
            }
        }
        drawPath(mark, palette.text)
    }
}

/**
 * The cover, with the previous and next covers a screen's width to either side. Tapping it
 * calls [onTap]. A change of song slides the strip one width, with the song that was showing
 * leaving to the side even when the new one was not its neighbour; dragging it and letting go
 * past a quarter of the screen, or flicking it, skips without changing whether music plays, the
 * strip running out the rest of the width at the pace of a song change. With no song beyond, it
 * gives way a little and settles back. The strip follows the song, not its place in the queue,
 * so reordering the queue around it does not slide it.
 */
@Composable
private fun ArtStrip(
    playback: Playback,
    queue: List<Playable>,
    index: Int,
    repeat: RepeatMode,
    onTap: () -> Unit,
    modifier: Modifier,
) {
    val slide = remember { Animatable(0f) }
    val current = queue.getOrNull(index)
    var shown by remember { mutableIntStateOf(index) }
    var shownItem by remember { mutableStateOf(current) }
    // The song sliding out, and which side it leaves by, while a change of song slides.
    var leaving by remember { mutableStateOf<Pair<Playable, Int>?>(null) }
    // A skip asked of the player and not yet seen: its direction, kept so a swipe past the end
    // and round to the start still slides onward, and the queue place it goes to, so a skip
    // between two copies of the same song is noticed although the song does not change.
    var swiped by remember { mutableIntStateOf(0) }
    var swipeTarget by remember { mutableStateOf<Int?>(null) }
    // Where a finger holds the strip; while set it is drawn here rather than from [slide].
    var held by remember { mutableStateOf<Float?>(null) }
    // How far the finger has carried the strip, which toward no song is more than it shows.
    var travel by remember { mutableFloatStateOf(0f) }
    // Set for a drag that caught the cover further out than giving way reaches; see caughtBeyondGive.
    var free by remember { mutableStateOf(false) }
    val fling by rememberUpdatedState(gemFlingSpeed())
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(Triple(index, queue.size, repeat))

    // Whether there is a song to skip to toward [direction].
    fun hasNeighbour(direction: Int): Boolean {
        val (now, size, mode) = latest
        return skipTarget(direction, now, size, mode) != null
    }

    // [from] is where a released drag left the strip, handed over to [slide] before it moves.
    fun skip(direction: Int, animate: Boolean, from: Float? = null) {
        val (now, size, mode) = latest
        val target = skipTarget(direction, now, size, mode)
        val leavingId = shownItem?.id
        scope.launch {
            if (from != null) {
                slide.snapTo(from)
                held = null
            }
            if (target == null) {
                slide.animateTo(0f, GemRelease.settle())
                return@launch
            }
            if (animate) slide.animateTo(-direction.toFloat(), GemRelease.finish(-direction - slide.value))
            // Recorded only now: a touch that interrupts the slide above ends this skip before
            // anything is asked of the player, and must not leave a direction behind.
            swiped = direction
            swipeTarget = target
            playback.skipTo(target, start = false)
            // If the player never moves, do not leave the strip stranded.
            delay(GemMotion.frames(30).toLong())
            if (swipeTarget == target && shownItem?.id == leavingId) {
                swiped = 0
                swipeTarget = null
                slide.animateTo(0f, GemRelease.settle())
            }
        }
    }

    LaunchedEffect(current?.id) {
        if (current?.id == shownItem?.id) return@LaunchedEffect
        val direction = if (swiped != 0) swiped else stripDirection(shown, index, queue.size)
        val draggedThere = slide.value == -direction.toFloat()
        val departing = shownItem
        swiped = 0
        swipeTarget = null
        shown = index
        shownItem = current
        leaving = null
        if (draggedThere || direction == 0 || departing == null) {
            slide.snapTo(0f)
        } else {
            // The new cover starts a width away, on the side it is coming from.
            leaving = departing to -direction
            try {
                slide.snapTo(direction.toFloat())
                slide.animateTo(0f, GemRelease.finish(1f))
            } finally {
                leaving = null
            }
        }
    }
    // A skip landed on another copy of the same song: the strip already shows it, so settle there.
    LaunchedEffect(index) {
        if (swipeTarget != index || current?.id != shownItem?.id) return@LaunchedEffect
        swiped = 0
        swipeTarget = null
        shown = index
        slide.snapTo(0f)
    }
    // The same song at a new place in the queue: follow it at once, unless a skip brought it there.
    val centre = if (current?.id == shownItem?.id && swipeTarget != index) index else shown

    BoxWithConstraints(modifier.fillMaxWidth().height(gemUnits(168f)).clipToBounds()) {
        val widthPx = constraints.maxWidth.toFloat()
        Box(
            Modifier
                .fillMaxSize()
                // The drag's own speed reading includes the lift, so a flick held still before
                // letting go counts as slow.
                .draggable(
                    rememberDraggableState { delta ->
                        travel = (travel + delta / widthPx).coerceIn(-1f, 1f)
                        held = stripDrag(travel, free || hasNeighbour(1), free || hasNeighbour(-1))
                    },
                    Orientation.Horizontal,
                    onDragStarted = {
                        held = slide.value
                        free = caughtBeyondGive(slide.value)
                        travel = stripTravel(slide.value, free || hasNeighbour(1), free || hasNeighbour(-1))
                        scope.launch { slide.stop() }
                    },
                    onDragStopped = { velocity ->
                        val at = held ?: slide.value
                        skip(stripRelease(at, velocity, fling), animate = true, from = at)
                    },
                )
                .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "show the controls", onClick = onTap)
                // Swiping has no equivalent for screen readers and switches; offer it as actions,
                // with play or pause beside them so it is one step away without the transport.
                .semantics {
                    contentDescription = "album art"
                    customActions = listOf(
                        CustomAccessibilityAction("play or pause") { playback.playPause(); true },
                        CustomAccessibilityAction("next song") { skip(1, animate = false); true },
                        CustomAccessibilityAction("previous song") { skip(-1, animate = false); true },
                    )
                },
        ) {
            for (k in centre - 1..centre + 1) {
                // Keyed by place, so a slot never shows its old cover for a frame after a change.
                key(k) {
                    val out = leaving
                    val item = if (out != null && k - centre == out.second) out.first else stripItem(queue, k, repeat)
                    if (item != null) {
                        AlbumArt(
                            item.artwork,
                            gemUnits(168f),
                            Modifier
                                .offset(x = gemUnits(16f))
                                .graphicsLayer { translationX = (k - centre + (held ?: slide.value)) * widthPx },
                        )
                    }
                }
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
    val timelineGlow = LocalFirmwareChrome.current.timelineGlow
    val position by playback.positionMs.collectAsState()
    val duration by playback.durationMs.collectAsState()
    var dragging by remember { mutableStateOf<Float?>(null) }
    val latestDuration by rememberUpdatedState(duration)
    val active = playing || dragging != null
    val fill by animateFloatAsState(
        if (active) 1f else 0.4f,
        tween(GemMotion.frames(if (active) 28 else 20), easing = LinearEasing),
        label = "progress fill",
    )
    val shownPosition = dragging?.let { seekTarget(it, duration) } ?: position
    val fraction = dragging ?: progressOf(position, duration)
    Box(modifier.width(gemUnits(168f))) {
        // The touch area ends before the song title's box begins.
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(gemUnits(20f))
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        // With no known length there is nowhere to seek to; a tap would restart the song.
                        onDragStart = { if (latestDuration > 0) dragging = (it.x / size.width).coerceIn(0f, 1f) },
                        onDragEnd = {
                            dragging?.let { playback.seek(seekTarget(it, latestDuration)) }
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
                        if (latestDuration > 0) playback.seek(seekTarget(it.x / size.width, latestDuration))
                    }
                }
                .semantics {
                    contentDescription = "position in the song"
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                    if (duration > 0) {
                        setProgress { value ->
                            playback.seek(seekTarget(value, duration))
                            true
                        }
                    }
                },
        ) {
            // The line is 2 units thick with its middle 3 units below the top, 2 clear of the
            // cover. The track is solid, so the picture behind does not show through it.
            val unit = size.width / 168f
            val y = 3f * unit
            val thickness = 2f * unit
            val tipX = size.width * fraction
            drawLine(palette.faint, Offset(0f, y), Offset(size.width, y), thickness, StrokeCap.Butt)
            drawLine(palette.text.copy(alpha = fill), Offset(0f, y), Offset(tipX, y), thickness, StrokeCap.Butt)
            if (timelineGlow != null && palette.isDark && active && fraction > 0f) {
                val glowPx = (12f * unit).roundToInt().coerceAtLeast(1)
                drawImage(
                    image = timelineGlow,
                    dstOffset = IntOffset((tipX - glowPx / 2f).roundToInt(), (y - glowPx / 2f).roundToInt()),
                    dstSize = IntSize(glowPx, glowPx),
                    alpha = fill,
                    colorFilter = ColorFilter.tint(palette.text, BlendMode.SrcIn),
                )
            }
        }
        // The times' line boxes start 4 below the top, just under the line, placed by baseline.
        Row(Modifier.fillMaxWidth()) {
            // Both through TypeText, so the pair draw the same shadow.
            TypeText(formatTime(shownPosition), GemType.Line.copy(color = palette.text), Modifier.weight(1f).hangFrom(4f, GemType.Line))
            TypeText(formatRemaining(shownPosition, duration), GemType.Line.copy(color = palette.text, textAlign = TextAlign.End), Modifier.hangFrom(4f, GemType.Line))
        }
    }
}

/**
 * The song title and, indented under it, the next few songs. A press lights the title and
 * brings the small lines up to full; a tap opens the song list, and holding it [onHold]. Only the
 * first [clear] of the small lines show; the rest fade aside, and back when there is room again.
 */
@Composable
internal fun TitleBlock(
    item: Playable,
    next: List<Playable>,
    place: Place,
    modifier: Modifier,
    clear: Int = next.size,
    onHold: () -> Unit,
    onOpen: () -> Unit,
) {
    val palette = LocalPalette.current
    val press = rememberPressGlow(TitleGlowOut)
    val glow = press::level
    PressHold(press, onTap = onOpen, onHold = onHold, tapLabel = null, holdLabel = SongMenuLabel, modifier = modifier.width(gemUnits(256f))) {
        // The title keeps to 180 units, clear of the screen's edge; the small lines run on.
        RowText(
            item.title,
            GemType.Song.copy(shadow = Shaded),
            palette.text,
            Modifier.width(gemUnits(180f)).hangFrom(0f, GemType.Song).trackPlace(place),
            glow = glow,
        )
        // Each line has a fixed place under the title, 14 units apart, whatever the type's own spacing.
        next.forEachIndexed { i, song ->
            key(i) {
                val shown by animateFloatAsState(
                    if (i < clear) 1f else 0f,
                    tween(GemMotion.frames(UpNextFade), easing = LinearEasing),
                    label = "up next",
                )
                RowText(
                    song.title,
                    GemType.UpNext,
                    palette.text,
                    Modifier
                        .padding(start = gemUnits(40f))
                        .hangFrom(UpNextFirst + UpNextStep * i, GemType.UpNext)
                        .graphicsLayer { alpha = lerp(0.5f, 1f, glow()) * shown },
                )
            }
        }
    }
}

/**
 * The artist's name: [lines] of [whole] in the heavy large type, the first baseline [firstBaseline]
 * units below the top of where it is put and each next one a line's step lower, lit by a press. A
 * tap calls [onTap], when there is one, and holding it [onHold], the song's menu. A name of two
 * lines grows upward past the top of its place, so the press area grows up with it, over the first
 * line's room alone ([firstRoom] units wide), and every drawn line takes the finger without the
 * area reaching across noise control's column beside a first line kept short of it.
 * [firstLine] is the first drawn line's own, which the artist page's header grows from.
 */
@Composable
internal fun ArtistName(
    lines: WrapLines,
    whole: String,
    firstBaseline: Float,
    firstRoom: Float,
    onTap: (() -> Unit)?,
    onHold: () -> Unit,
    firstLine: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val press = rememberPressGlow(ArtistGlowOut)
    PressHold(press, onTap, onHold, tapLabel = "open the artist", holdLabel = SongMenuLabel, modifier = Modifier.fillMaxWidth()) {
        WrapScrollText(lines, whole, GemType.BigHeavy, palette.text, firstBaseline, ArtistLinePitch, glow = press::level, firstLine = firstLine)
    }
    val above = artistReachAbove(firstBaseline)
    if (above > 0f) {
        // The same press over the first line's marks above the place, heard once, through the
        // area under it.
        PressHold(
            press,
            onTap,
            onHold,
            tapLabel = null,
            holdLabel = SongMenuLabel,
            modifier = Modifier.offset(y = gemUnits(-above)).size(gemUnits(firstRoom), gemUnits(above)).semantics { hideFromAccessibility() },
        )
    }
}

// What holding the artist's name or the song's title offers, for a screen reader.
private const val SongMenuLabel = "song menu"
