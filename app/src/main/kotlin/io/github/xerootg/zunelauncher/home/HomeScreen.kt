package io.github.xerootg.zunelauncher.home

import io.github.xerootg.zunelauncher.ui.AllLines
import io.github.xerootg.zunelauncher.ui.RowPicture
import io.github.xerootg.zunelauncher.ui.hangFrom
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.collectIsPressedAsState
import io.github.xerootg.zunelauncher.ui.zuneUnits
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.apps.AppListRow
import io.github.xerootg.zunelauncher.automation.PinTap
import io.github.xerootg.zunelauncher.automation.Pinned
import io.github.xerootg.zunelauncher.automation.actionLine
import io.github.xerootg.zunelauncher.automation.pinTap
import io.github.xerootg.zunelauncher.automation.pinnedLine
import io.github.xerootg.zunelauncher.apps.Internet
import io.github.xerootg.zunelauncher.apps.ShortcutPinRow
import io.github.xerootg.zunelauncher.apps.rememberPinnedShortcuts
import io.github.xerootg.zunelauncher.apps.quickList
import io.github.xerootg.zunelauncher.apps.defaultBrowser
import io.github.xerootg.zunelauncher.apps.openWebChooser
import io.github.xerootg.zunelauncher.apps.launchApp
import io.github.xerootg.zunelauncher.data.NotificationService
import io.github.xerootg.zunelauncher.data.Contact
import io.github.xerootg.zunelauncher.data.Pin
import io.github.xerootg.zunelauncher.earbuds.EarbudsQuickRow
import io.github.xerootg.zunelauncher.messaging.newConversationsLine
import io.github.xerootg.zunelauncher.messaging.rememberInbox
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.music.AlbumArt
import io.github.xerootg.zunelauncher.music.nowPlayingLine
import io.github.xerootg.zunelauncher.navigation.NO_MAPS
import io.github.xerootg.zunelauncher.navigation.mapsKnown
import io.github.xerootg.zunelauncher.navigation.rememberMaps
import io.github.xerootg.zunelauncher.navigation.startDirections
import io.github.xerootg.zunelauncher.motion.LocalTilt
import io.github.xerootg.zunelauncher.motion.LocalTransition
import io.github.xerootg.zunelauncher.motion.turnInDepth
import io.github.xerootg.zunelauncher.motion.Phase
import io.github.xerootg.zunelauncher.motion.Settle
import io.github.xerootg.zunelauncher.motion.ZuneMotion
import io.github.xerootg.zunelauncher.motion.zuneHomeContent
import io.github.xerootg.zunelauncher.ui.LocalOverlay
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.MenuAction
import io.github.xerootg.zunelauncher.ui.rememberPullDown
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneText
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.rootRect
import kotlinx.coroutines.launch
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import io.github.xerootg.zunelauncher.media.PlayState
import io.github.xerootg.zunelauncher.media.Playable
import io.github.xerootg.zunelauncher.motion.canvasPx
import io.github.xerootg.zunelauncher.motion.rememberHold
import io.github.xerootg.zunelauncher.motion.units
import io.github.xerootg.zunelauncher.motion.zuneHold
import io.github.xerootg.zunelauncher.ui.RoundButton
import io.github.xerootg.zunelauncher.ui.RoundSpec
import io.github.xerootg.zunelauncher.ui.RowText
import io.github.xerootg.zunelauncher.ui.RunOut
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import kotlin.math.roundToInt

/** 0 = main menu in front, 1 = quick list in front. */
class HomeState {
    val reveal = Animatable(0f)

    /**
     * Open, opening, closing or held part way by a drag: anything but settled behind the menu.
     * A close cut short leaves the target at 0 with the list still part way, and that must read
     * as open so the next press finishes the close.
     */
    val quickListOpen: Boolean get() = reveal.value > 0f || reveal.targetValue > 0f

    suspend fun open() {
        reveal.animateTo(1f, tween(ZuneMotion.HomeSwitch, easing = Settle.Firm))
    }

    suspend fun close() {
        reveal.animateTo(0f, tween(ZuneMotion.HomeSwitch, easing = Settle.Firm))
    }
}

private class MenuEntry(
    val key: String,
    val label: String,
    /** Why the entry cannot be used yet; null when it works. */
    val blocked: String? = null,
    /** A small line under a usable word, such as what is playing. */
    val detail: String? = null,
    val target: Screen? = null,
    val action: (() -> Unit)? = null,
    /** What holding the word does, when it does anything. */
    val hold: (() -> Unit)? = null,
)

// How far behind the glass the layer at the back sits, in units, so it separates a little from
// the one in front as the screen turns. The layers are shrunk to fit beside each other, not by
// distance, so their size says nothing about depth. The menu at the back slides about 6 units at
// the full turn. The quick list at the back sits against the left edge, its rows only about 5
// units in, so it sits shallower and slides about 2 units, never past the edge.
private const val MenuBackDepth = 80f
private const val QuickListBackDepth = 25f

// The depth of each layer for a reveal of 0..1; the layer in front is at the glass.
private fun quickListDepth(reveal: Float) = lerp(QuickListBackDepth, 0f, reveal)
private fun menuDepth(reveal: Float) = lerp(0f, MenuBackDepth, reveal)

@Composable
fun HomeScreen(
    app: ZuneApp,
    state: HomeState,
    onOpen: (Screen, HeroOrigin) -> Unit,
    onOpenContact: (Contact) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onOpenEarbuds: () -> Unit,
    expandNotifications: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val playing by app.playback.current.collectAsState()
    val queued by app.playback.queue.collectAsState()
    val ongoing by app.playback.ongoing.collectAsState()
    // What is playing shows under "music" for as long as anything is queued; with nothing queued,
    // why the play button beside it cannot shuffle the library, if it cannot.
    val anyMusic by app.library.anyMusic.collectAsState()
    val readable by app.library.musicReadable.collectAsState()
    val musicTrouble by app.library.musicTrouble.collectAsState()
    val reach = musicReach(anyMusic, readable, musicTrouble)
    val musicLine = playing?.takeIf { queued.isNotEmpty() }?.let(::nowPlayingLine) ?: reach.line
    // How many conversations are new, in words, under "messaging".
    val inbox = rememberInbox(app)
    val messagingLine = if (inbox.access) newConversationsLine(inbox.conversations.size) else null
    // The default browser is changed in system settings, so it is asked for again each time the
    // launcher comes back to the front, and when the apps change.
    val context = LocalContext.current
    val overlay = LocalOverlay.current
    val apps by app.apps.apps.collectAsState()
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    val browser = remember(apps, resumes) { defaultBrowser(context, apps) }
    val appsLoaded = apps.isNotEmpty()
    val entries = remember(musicLine, messagingLine, browser, appsLoaded) {
        listOf(
            MenuEntry("music", "music", target = Screen.Music, detail = musicLine),
            MenuEntry("videos", "videos", target = Screen.Videos),
            MenuEntry("podcasts", "podcasts", target = Screen.Podcasts),
            MenuEntry("marketplace", "marketplace", target = Screen.Marketplace),
            MenuEntry(
                "internet",
                "internet",
                // The apps list arrives a moment after start; until then nothing is known to be
                // missing, so the entry is not greyed and a tap simply does nothing yet.
                blocked = if (browser == null && appsLoaded) "no web browser is installed" else null,
                // The browser's own launch screen, so it opens where it was left. With several
                // browsers and no default, the system's chooser, so the owner picks.
                action = {
                    when (browser) {
                        is Internet.Browser -> launchApp(app, browser.entry)
                        Internet.Chooser -> openWebChooser(context)
                        null -> Unit
                    }
                },
                hold = (browser as? Internet.Browser)?.entry?.let { b -> { overlay.show(b.label, listOf(MenuAction("app info") { app.apps.openInfo(b) })) } },
            ),
            MenuEntry("navigation", "navigation", target = Screen.Navigation),
            MenuEntry("automation", "automation", target = Screen.Automation()),
            MenuEntry("contacts", "contacts", target = Screen.Contacts),
            MenuEntry("messaging", "messaging", target = Screen.Messaging, detail = messagingLine),
            MenuEntry("phone", "phone", action = { app.contacts.dial(null) }),
            MenuEntry("apps", "apps", target = Screen.Apps),
            MenuEntry("settings", "settings", target = Screen.Settings),
        )
    }

    val tilt = LocalTilt.current
    val menuScroll = rememberScrollState()
    val menuTop = rememberMenuTop()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        val stripWidth = maxWidth * (52f / 272f)
        val menuButtonWidth = maxWidth * 0.3f
        val drag = rememberDraggableState { delta ->
            scope.launch { state.reveal.snapTo((state.reveal.value + delta / (widthPx * 0.7f)).coerceIn(0f, 1f)) }
        }
        // Playback gathers the shuffle in its own scope, so neither a swipe that takes the button
        // away nor an app opening part way through gathering the songs drops it.
        val stripTap: () -> Unit = {
            when {
                queuedKind(playing, queued) == Queued.Audio -> app.playback.playPause()
                // The music page asks for access and says what is wrong with a source, so the
                // button leads there.
                reach == MusicReach.NoAccess || reach == MusicReach.Unreachable -> onOpen(Screen.Music, HeroOrigin("strip", null))
                else -> app.playback.shuffle { app.library.trackPage(0, StripShuffle) }
            }
        }
        // Gone once it has faded out, so an unseen button never takes a tap meant for the strip.
        val stripShown by remember { derivedStateOf { state.reveal.value < StripFadeEnd } }
        Box(
            Modifier.fillMaxSize().draggable(
                state = drag,
                orientation = Orientation.Horizontal,
                onDragStopped = { velocity ->
                    val open = if (kotlin.math.abs(velocity) > 600f) velocity > 0f else state.reveal.value > 0.5f
                    if (open) state.open() else state.close()
                },
            ),
        ) {
            // The quick list's window fades in at its top edge while it is at the back. The fade is
            // drawn over the whole screen, not the list's own layer: that layer is the list's
            // unscaled height, several screens tall at the back, far too large to draw apart.
            Box(
                Modifier
                    .fillMaxSize()
                    // Full size here, so the screen's own turn pivots where the menu's does.
                    .zuneHomeContent()
                    // Lets the node below be narrower than the screen and keeps it at the left
                    // edge; a node held to the full width would be centred instead.
                    .wrapContentWidth(Alignment.Start, unbounded = true)
                    // While the list is drawn apart, its layer is only as wide as the list reaches,
                    // so the buffer redrawn on every turn of the screen is a strip, not the screen.
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight))
                        val width = HomeLayers.layerWidth(state.reveal.value, placeable.width)
                        layout(width, placeable.height) { placeable.place(0, 0) }
                    }
                    .graphicsLayer {
                        // Drawn apart, so the fade takes from the list alone; gone once it is in front.
                        // The list's dimming at the back is here too, so it never needs a layer of its own.
                        val r = state.reveal.value
                        compositingStrategy = if (r < 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                        alpha = lerp(0.6f, 1f, r)
                    }
                    .drawWithContent {
                        drawContent()
                        val r = state.reveal.value
                        if (r >= 1f) return@drawWithContent
                        val top = HomeLayers.quickTop(r, size.height)
                        val fade = canvasPx(HomeLayers.FadeUnits, widthPx)
                        drawRect(
                            Brush.verticalGradient(0f to Color.Black.copy(alpha = r), 1f to Color.Black, startY = top, endY = top + fade),
                            topLeft = Offset(0f, top),
                            size = Size(size.width, fade),
                            blendMode = BlendMode.DstIn,
                        )
                    },
            ) {
                QuickList(
                    app = app,
                    reveal = { state.reveal.value },
                    onOpenScreen = { onOpen(it, HeroOrigin("pin", null)) },
                    onOpenContact = onOpenContact,
                    onOpenNowPlaying = onOpenNowPlaying,
                    onOpenEarbuds = onOpenEarbuds,
                    modifier = Modifier
                        // Laid out as tall as it must be for its scaled window to reach the foot of
                        // the screen, and as wide as its rows, whatever the reveal.
                        .layout { measurable, constraints ->
                            val r = state.reveal.value
                            val width = canvasPx(HomeLayers.QuickWidth, widthPx).roundToInt()
                            val height = HomeLayers.quickHeight(r, heightPx).roundToInt()
                            val placeable = measurable.measure(Constraints.fixed(width, height))
                            layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, 0) }
                        }
                        .graphicsLayer {
                            val r = state.reveal.value
                            transformOrigin = TransformOrigin(0f, 0f)
                            val scale = HomeLayers.quickScale(r)
                            scaleX = scale
                            scaleY = scale
                            translationX = units(HomeLayers.quickLeft(r), widthPx)
                            translationY = HomeLayers.quickTop(r, heightPx)
                            turnInDepth(tilt, quickListDepth(r), widthPx)
                        },
                )
            }
            MainMenu(
                entries = entries,
                scroll = menuScroll,
                onOpen = onOpen,
                expandNotifications = expandNotifications,
                modifier = Modifier
                    .zuneHomeContent()
                    .graphicsLayer {
                        val r = state.reveal.value
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        val scale = HomeLayers.menuScale(r)
                        scaleX = scale
                        scaleY = scale
                        translationX = units(HomeLayers.menuShift(r), widthPx)
                        alpha = lerp(1f, 0.6f, r)
                        turnInDepth(tilt, menuDepth(r), widthPx)
                    }
                    .padding(start = stripWidth),
            )
            // Whichever layer is in the background acts as one big button that brings it forward.
            // It shifts with its layer as the screen turns, so it stays over what it stands for.
            val quiet = remember { MutableInteractionSource() }
            if (state.reveal.value < 0.5f) {
                Box(
                    Modifier
                        .graphicsLayer { turnInDepth(tilt, quickListDepth(state.reveal.value), widthPx) }
                        .fillMaxHeight().width(stripWidth)
                        .clickable(quiet, indication = null) { scope.launch { state.open() } },
                )
                // Over the strip, so it takes its own taps, and level with the first menu word as
                // the menu scrolls.
                if (stripShown) {
                    StripPlay(
                        stripState(queuedKind(playing, queued) == Queued.Audio, ongoing, reach),
                        Modifier.zuneHomeContent().offset { IntOffset(0, menuTop() - menuScroll.value) },
                        alpha = { 1f - state.reveal.value / StripFadeEnd },
                        onClick = stripTap,
                    )
                }
            } else {
                Box(
                    Modifier.align(Alignment.CenterEnd)
                        .graphicsLayer { turnInDepth(tilt, menuDepth(state.reveal.value), widthPx) }
                        .fillMaxHeight().width(menuButtonWidth)
                        .clickable(quiet, indication = null) { scope.launch { state.close() } },
                )
            }
        }
    }
}

// The menu's first row starts this far from the top of the screen, and blank space follows its
// last row, in units.
private const val MenuTop = 70f
private const val MenuFoot = 68f

/** Where the menu's first row starts, in pixels: [MenuTop] units down, or under the status bar if that is lower. */
@Composable
private fun rememberMenuTop(): Density.() -> Int {
    val unit = zuneUnits(1f)
    val statusBar = WindowInsets.statusBars
    return { maxOf((unit * MenuTop).roundToPx(), statusBar.getTop(this)) }
}

// How far in from the strip a menu word starts, in units.
private const val WordLeft = 8f

// Where the line under a menu word goes, in units from its row's top and its word's left, and how
// wide it may run.
private const val LineTop = 44f
private const val LineLeft = 8f
private const val LineWidth = 147f

// How a held menu word's glow builds and goes, in frames, and how far it spreads, in units.
private const val GlowIn = 28
private const val GlowOut = 8
private const val GlowSpread = 8f

/**
 * The menu: one word to a 64-unit row, each hung from its row's top so every word keeps the same
 * place whether or not a line sits under it. A word longer than the room runs on to the screen's
 * edge and is cut there, never wrapped, shrunk or ended with an ellipsis; the line under it keeps
 * to [LineWidth] units. Every row takes a touch across the whole width beside the strip.
 */
@Composable
private fun MainMenu(
    entries: List<MenuEntry>,
    scroll: ScrollState,
    onOpen: (Screen, HeroOrigin) -> Unit,
    expandNotifications: () -> Unit,
    modifier: Modifier,
) {
    val palette = LocalPalette.current
    val transition = LocalTransition.current
    val density = LocalDensity.current
    // Pulling down past the top of the menu opens the notification shade.
    val pull = rememberPullDown(expandNotifications)
    val menuTop = rememberMenuTop()
    val top = with(density) { density.menuTop().toDp() }
    Column(
        modifier
            .fillMaxSize()
            .nestedScroll(pull)
            .verticalScroll(scroll)
            .navigationBarsPadding()
            .padding(top = top, bottom = zuneUnits(MenuFoot)),
    ) {
        for (entry in entries) {
            var bounds by remember { mutableStateOf(Rect.Zero) }
            val source = remember { MutableInteractionSource() }
            val pressed by source.collectIsPressedAsState()
            // The word's glow builds while it is held and dies away once let go.
            val glow = remember { Animatable(0f) }
            LaunchedEffect(pressed) {
                glow.animateTo(if (pressed) 1f else 0f, tween(ZuneMotion.frames(if (pressed) GlowIn else GlowOut), easing = LinearEasing))
            }
            val line = entry.blocked ?: entry.detail
            // The word and line stand in from the row's start, so the row's touch reaches the strip.
            val wordLeft = zuneUnits(WordLeft)
            val lineLeft = zuneUnits(WordLeft + LineLeft)
            val lineWidth = zuneUnits(LineWidth)
            Layout(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(zuneUnits(64f))
                    .combinedClickable(
                        source,
                        indication = null,
                        enabled = entry.blocked == null,
                        onLongClickLabel = entry.hold?.let { "app menu" },
                        onLongClick = entry.hold,
                    ) {
                        entry.action?.invoke()
                        entry.target?.let { onOpen(it, HeroOrigin(entry.key, bounds)) }
                    },
                content = {
                    RowText(
                        entry.label,
                        ZuneType.Menu,
                        if (entry.blocked == null) palette.text else palette.faint,
                        Modifier
                            .hangFrom(0f, ZuneType.Menu)
                            // The word's own box, where it hangs in the row, for the header to fly from.
                            .onGloballyPositioned { bounds = it.rootRect() }
                            // The flying header stands in for this word during its transition.
                            .graphicsLayer { alpha = if (transition.phase != Phase.Idle && transition.hiddenHeroKey == entry.key) 0f else 1f },
                        glow = { glow.value },
                        glowBlur = GlowSpread,
                    )
                    if (line != null) {
                        ZuneText(line, ZuneType.MenuLine, Modifier.hangFrom(LineTop, ZuneType.MenuLine), color = palette.text.copy(alpha = 0.4f))
                    }
                },
            ) { measurables, constraints ->
                // The word is measured with no width limit, so a long one runs past the edge rather
                // than breaking; the line keeps to its own width.
                val room = constraints.maxHeight
                val word = measurables[0].measure(Constraints(maxHeight = room))
                val under = measurables.getOrNull(1)?.measure(Constraints(maxWidth = lineWidth.roundToPx(), maxHeight = room))
                layout(constraints.maxWidth, room) {
                    word.place(wordLeft.roundToPx(), 0)
                    under?.place(lineLeft.roundToPx(), 0)
                }
            }
        }
    }
}

/** How many of the library's songs the strip's play button shuffles, at most, when nothing is queued. */
private const val StripShuffle = 5000

/** The reveal by which the strip's play button has faded out as the quick list comes forward. */
private const val StripFadeEnd = 0.25f

/**
 * The round play button in the strip beside the first menu word: it plays or pauses what is
 * queued, showing the pause mark while a tap would pause, or with nothing queued plays the
 * whole library in a shuffled order. With no music anywhere it stays, greyed, and the line under
 * "music" says why. [alpha] fades it out as the quick list comes forward.
 */
@Composable
private fun StripPlay(strip: StripState, modifier: Modifier, alpha: () -> Float, onClick: () -> Unit) {
    RoundButton(
        if (strip.pauses) ZuneIcon.Pause else ZuneIcon.Play,
        RoundSpec.Strip,
        modifier.graphicsLayer { this.alpha = alpha() },
        enabled = strip.enabled,
        description = strip.description,
        // The ring's middle 30 units in, though the cell starts at the screen's edge.
        iconOffset = DpOffset(zuneUnits(StripPlayShift), zuneUnits(0f)),
        onClick = onClick,
    )
}

/** How far right of its cell's middle the strip's play button is drawn, in units. */
private const val StripPlayShift = 4f

// A quick-list heading's band and where its text hangs in it, in units, and how far in it starts
// from a row's own edge.
private const val HeadingBand = 92f
private const val HeadingTop = 30f
private const val HeadingLeft = 4f

/** Blank space above the quick list's first entry in front, in units, before its scale. */
private const val QuickTop = 34f

/** A heading over a part of the quick list: a large dim word in a tall band. */
@Composable
private fun QuickHeading(text: String) {
    Box(Modifier.fillMaxWidth().height(zuneUnits(HeadingBand)).semantics { heading() }) {
        ZuneText(
            text,
            ZuneType.QuickHeading,
            Modifier.padding(start = zuneUnits(HeadingLeft)).hangFrom(HeadingTop, ZuneType.QuickHeading),
            color = LocalPalette.current.text.copy(alpha = 0.4f),
        )
    }
}

/** The caption under the cover of what is playing. */
private val NowCaption = ZuneType.Strong.copy(fontSize = 26.sp, lineHeight = 30.sp)

/** What is playing, as a cover as wide as the quick list with its song under it; a tap opens now playing. */
@Composable
private fun NowPlayingTile(now: Playable, onOpen: () -> Unit) {
    val hold = rememberHold()
    val song = nowPlayingLine(now)
    Column(
        Modifier
            .fillMaxWidth()
            .zuneHold(hold, null, onOpen)
            // Spoken as one line saying what it is, not the caption alone.
            .clearAndSetSemantics { contentDescription = "now playing, $song" }
            .padding(horizontal = zuneUnits(8f)),
    ) {
        AlbumArt(now.artwork, zuneUnits(TileCover))
        RowText(song, NowCaption, LocalPalette.current.text, Modifier.hangFrom(4f, NowCaption), glow = hold::level)
    }
}

/** The width of the quick list's content, and of the cover of what is playing, in units. */
private const val TileCover = 164f

@Composable
private fun QuickList(
    app: ZuneApp,
    reveal: () -> Float,
    onOpenScreen: (Screen) -> Unit,
    onOpenContact: (Contact) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onOpenEarbuds: () -> Unit,
    modifier: Modifier,
) {
    val palette = LocalPalette.current
    val overlay = LocalOverlay.current
    val playing by app.playback.current.collectAsState()
    val queued by app.playback.queue.collectAsState()
    val playState by app.playback.state.collectAsState()
    val apps by app.apps.apps.collectAsState()
    val notes by NotificationService.notes.collectAsState()
    val places by app.places.places.collectAsState()
    val maps = rememberMaps(app, wanted = app.prefs.pins.any { it is Pin.Place })
    val noMaps = maps == null && mapsKnown(app)
    // A pin for a place that is no longer saved would sit unseen with no way to unpin it. A list
    // that could not be read is left alone, so its pins are still there if it reads again.
    LaunchedEffect(places) {
        if (app.places.unreadable) return@LaunchedEffect
        app.prefs.pins.filter { pin -> pin is Pin.Place && places.none { it.id == pin.id } }.forEach(app.prefs::unpin)
    }
    // Followed so the pinned actions are asked again whenever anything about them changes.
    val automationNow by app.automation.updates.collectAsState()
    val fired by app.automation.firer.feedback.collectAsState()
    // A pin for an action that no longer exists goes with it. Each source says Gone only when it
    // is sure: not before its list is read, and not while its list cannot be read.
    LaunchedEffect(automationNow) {
        app.prefs.pins.filter { it is Pin.Action && app.automation.pinned(it) == Pinned.Gone }.forEach(app.prefs::unpin)
    }
    val context = LocalContext.current
    val hidden by app.prefs.hiddenApps.collectAsState()
    val shortcuts = rememberPinnedShortcuts(app, app.prefs.pins.filterIsInstance<Pin.Shortcut>())
    val byKey = remember(apps) { apps.associateBy { it.key } }
    val shown = quickList(app.prefs.pins, app.prefs.recents, hidden)
    // A package can have several launcher activities; the first stands for it.
    val byOwner = remember(apps) { apps.asReversed().associateBy { it.owner } }
    val unit = zuneUnits(1f)
    val statusBar = WindowInsets.statusBars
    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = zuneUnits(RunOut)),
    ) {
        // In front the list starts near the top, clear of the status bar; at the back it starts
        // further down its window, past the fading edge. Read while laying out, so the switch
        // does not compose the list again every frame.
        Spacer(
            Modifier.fillMaxWidth().layout { measurable, constraints ->
                val front = maxOf(QuickTop * unit.toPx(), statusBar.getTop(this) / HomeLayers.QuickFrontScale)
                val height = (HomeLayers.quickContentTop(reveal(), front / unit.toPx()) * unit.toPx()).roundToInt()
                val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
                layout(placeable.width, height) { placeable.place(0, 0) }
            },
        )
        // The connected earbuds come first, and only while connected.
        val earbudsOn by app.earbuds.connected.collectAsState()
        if (earbudsOn) EarbudsQuickRow(app.earbuds, onOpenEarbuds)
        val now = playing
        if (now != null && queued.isNotEmpty()) {
            QuickHeading(if (playState == PlayState.Playing || playState == PlayState.Buffering) "playing" else "paused")
            NowPlayingTile(now, onOpenNowPlaying)
        }
        // Apps with something new come first, each carrying its own notification.
        val fresh = remember(notes, byOwner) {
            notes.entries.sortedByDescending { it.value.first().time }.mapNotNull { byOwner[it.key] }
        }
        if (fresh.isNotEmpty()) {
            QuickHeading("new")
            for (entry in fresh) AppListRow(app, entry, notes[entry.owner])
        }
        QuickHeading("pins")
        if (shown.pins.isEmpty()) {
            ZuneText(
                "long-press an app, a contact, a place or an action to pin it here",
                PinsHint,
                Modifier.padding(start = zuneUnits(8f)).width(zuneUnits(TileCover)),
                maxLines = AllLines,
            )
        }
        // Each pin keeps its own state, so removing one never hands its icon to the next.
        for (pin in shown.pins) key(pin.identity) {
            when (pin) {
                is Pin.App -> {
                    val entry = byKey[pin.key] ?: continue
                    AppListRow(app, entry, notes[entry.owner])
                }
                is Pin.Shortcut -> ShortcutPinRow(app, pin, byKey[pin.appKey], shortcuts)
                is Pin.Contact -> {
                    val contact = Contact(pin.id, pin.lookup, pin.name, starred = false)
                    ZuneRow(
                        title = pin.name,
                        leading = { InitialTile(pin.name) },
                        onLongClick = {
                            overlay.show(pin.name, listOf(MenuAction("unpin from home") { app.prefs.togglePin(pin) }))
                        },
                        onClick = { onOpenContact(contact) },
                    )
                }
                is Pin.Place -> {
                    val place = places.firstOrNull { it.id == pin.id } ?: continue
                    val unpin = { overlay.show(place.name, listOf(MenuAction("unpin from home") { app.prefs.togglePin(pin) })) }
                    // A tap starts directions; with no maps app the pin stays, greyed, saying why.
                    ZuneRow(
                        title = place.name,
                        detail = if (noMaps) NO_MAPS else place.address,
                        detailLines = if (noMaps) AllLines else 2,
                        titleColor = if (noMaps) palette.faint else Color.Unspecified,
                        leading = { InitialTile(place.name) },
                        onLongClick = unpin,
                        onClick = { maps?.let { startDirections(context, it, place) } },
                    )
                }
                is Pin.Action -> {
                    val what = app.automation.pinned(pin)
                    val name = when (what) {
                        is Pinned.Known -> what.action.name
                        is Pinned.Opens -> what.name
                        is Pinned.Unavailable -> what.name
                        Pinned.Gone -> continue
                    }
                    val known = (what as? Pinned.Known)?.action
                    val line = when (what) {
                        is Pinned.Known -> actionLine(what.action, fired[pin.id], pinnedLine(what.action))
                        is Pinned.Opens -> what.line
                        is Pinned.Unavailable -> what.line
                        Pinned.Gone -> null
                    }
                    ZuneRow(
                        title = name,
                        detail = line,
                        titleColor = if (what is Pinned.Unavailable) palette.faint else Color.Unspecified,
                        leading = { InitialTile(name) },
                        onLongClick = { overlay.show(name, listOf(MenuAction("unpin from home") { app.prefs.togglePin(pin) })) },
                        onClick = {
                            // Only a plain action fires from here; anything else opens its page.
                            when (val decided = pinTap(known)) {
                                is PinTap.Fire -> app.automation.firer.fire(decided.request)
                                PinTap.OpenPage -> onOpenScreen(Screen.Automation(pin.id))
                            }
                        },
                    )
                }
            }
        }
        val recents = shown.history.mapNotNull { byKey[it] }
        if (recents.isNotEmpty()) {
            QuickHeading("history")
            for (entry in recents) AppListRow(app, entry, notes[entry.owner])
        }
    }
}

/** The line shown in place of pins when there are none, its lines set close. */
private val PinsHint = ZuneType.Note.copy(lineHeight = 22.sp)

@Composable
fun InitialTile(name: String) {
    Box(Modifier.size(zuneUnits(RowPicture)).background(LocalPalette.current.accent), contentAlignment = Alignment.Center) {
        ZuneText(name.trim().take(1).uppercase(), ZuneType.Item, color = Color.White)
    }
}
