package io.github.xerootg.gemstone.home

import io.github.xerootg.gemstone.ui.heroWord
import io.github.xerootg.gemstone.ui.rememberHeroWord
import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.RowPicture
import io.github.xerootg.gemstone.ui.RowPictureLarge
import io.github.xerootg.gemstone.ui.IdentityPicture
import androidx.compose.ui.text.TextStyle
import io.github.xerootg.gemstone.ui.hangFrom
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.collectIsPressedAsState
import io.github.xerootg.gemstone.ui.gemUnits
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.market.appUpdatesLine
import io.github.xerootg.gemstone.market.rememberUpdateCount
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.apps.AppListRow
import io.github.xerootg.gemstone.contacts.MethodPinRow
import io.github.xerootg.gemstone.chats.ChatLinkPinRow
import io.github.xerootg.gemstone.automation.PinTap
import io.github.xerootg.gemstone.automation.Pinned
import io.github.xerootg.gemstone.automation.actionLine
import io.github.xerootg.gemstone.automation.pinTap
import io.github.xerootg.gemstone.automation.pinnedLine
import io.github.xerootg.gemstone.automation.rememberHaAppEntry
import io.github.xerootg.gemstone.automation.homeassistant.HA_PROVIDER
import io.github.xerootg.gemstone.automation.homeassistant.HaDomain
import io.github.xerootg.gemstone.calendar.EventRow
import io.github.xerootg.gemstone.calendar.rememberNow
import io.github.xerootg.gemstone.calendar.rememberTimeSetting
import io.github.xerootg.gemstone.calendar.TodayTaskRow
import io.github.xerootg.gemstone.calendar.dateOf
import io.github.xerootg.gemstone.calendar.rememberTodayAhead
import io.github.xerootg.gemstone.calendar.rememberTodayTasks
import io.github.xerootg.gemstone.apps.Internet
import io.github.xerootg.gemstone.apps.ShortcutPinRow
import io.github.xerootg.gemstone.apps.drawnPins
import io.github.xerootg.gemstone.apps.rememberPinnedShortcuts
import io.github.xerootg.gemstone.apps.quickList
import io.github.xerootg.gemstone.apps.defaultBrowser
import io.github.xerootg.gemstone.apps.openWebChooser
import io.github.xerootg.gemstone.apps.launchApp
import io.github.xerootg.gemstone.data.NotificationService
import io.github.xerootg.gemstone.data.Contact
import io.github.xerootg.gemstone.data.Pin
import io.github.xerootg.gemstone.data.AppEntry
import io.github.xerootg.gemstone.data.HomeSection
import io.github.xerootg.gemstone.data.Note
import io.github.xerootg.gemstone.data.NotesView
import io.github.xerootg.gemstone.earbuds.EarbudsQuickRow
import io.github.xerootg.gemstone.messaging.newConversationsLine
import io.github.xerootg.gemstone.email.newMailLine
import io.github.xerootg.gemstone.email.rememberMail
import io.github.xerootg.gemstone.messaging.rememberInbox
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.music.AlbumArt
import io.github.xerootg.gemstone.music.nowPlayingLine
import io.github.xerootg.gemstone.navigation.PlaceWayRow
import io.github.xerootg.gemstone.navigation.rememberNavigation
import io.github.xerootg.gemstone.motion.LocalTilt
import io.github.xerootg.gemstone.motion.turnInDepth
import io.github.xerootg.gemstone.motion.Settle
import io.github.xerootg.gemstone.motion.GemMotion
import io.github.xerootg.gemstone.motion.gemContent
import io.github.xerootg.gemstone.motion.gemStrip
import io.github.xerootg.gemstone.motion.edgeOffset
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.MenuAction
import io.github.xerootg.gemstone.ui.rememberPullDown
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.StatusInset
import io.github.xerootg.gemstone.ui.Status
import io.github.xerootg.gemstone.ui.GemType
import kotlinx.coroutines.launch
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import io.github.xerootg.gemstone.media.PlayState
import io.github.xerootg.gemstone.media.Playable
import io.github.xerootg.gemstone.motion.rememberHold
import io.github.xerootg.gemstone.motion.units
import io.github.xerootg.gemstone.motion.gemHold
import io.github.xerootg.gemstone.ui.RoundButton
import io.github.xerootg.gemstone.ui.RoundSpec
import io.github.xerootg.gemstone.ui.RowText
import io.github.xerootg.gemstone.ui.RunOut
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.TitleTone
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
        reveal.animateTo(1f, tween(GemMotion.HomeSwitch, easing = Settle.Firm))
    }

    suspend fun close() {
        reveal.animateTo(0f, tween(GemMotion.HomeSwitch, easing = Settle.Firm))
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
    app: GemApp,
    state: HomeState,
    onOpen: (Screen, HeroOrigin) -> Unit,
    onOpenContact: (Contact) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onOpenEarbuds: () -> Unit,
    expandNotifications: () -> Unit,
    requestContacts: () -> Unit,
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
    // How much mail is new across the accounts shown, in words, under "email".
    val mailLine = newMailLine(rememberMail(app).total)
    // How many apps the marketplace can update, in words, under "marketplace".
    val marketLine = appUpdatesLine(rememberUpdateCount(app))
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
    val entries = remember(musicLine, messagingLine, mailLine, marketLine, browser, appsLoaded) {
        listOf(
            MenuEntry("music", "music", target = Screen.Music, detail = musicLine),
            MenuEntry("videos", "videos", target = Screen.Videos),
            MenuEntry("pictures", "pictures", target = Screen.Pictures),
            MenuEntry("podcasts", "podcasts", target = Screen.Podcasts),
            MenuEntry("marketplace", "marketplace", target = Screen.Marketplace, detail = marketLine),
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
            MenuEntry("email", "email", target = Screen.Email, detail = mailLine),
            MenuEntry("calendar", "calendar", target = Screen.Calendar),
            MenuEntry("phone", "phone", action = { app.contacts.dial(null) }),
            MenuEntry("apps", "apps", target = Screen.Apps),
            MenuEntry("settings", "settings", target = Screen.Settings),
        )
    }

    val tilt = LocalTilt.current
    val menuScroll = rememberScrollState()
    // Held here, so the strip's play button can stay level with the menu pulled past its ends.
    val menuEdge = rememberOverscrollEffect()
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
                    .gemStrip()
                    .quickListWindow({ state.reveal.value }, widthPx),
            ) {
                QuickList(
                    app = app,
                    reveal = { state.reveal.value },
                    onOpenScreen = { onOpen(it, HeroOrigin("pin", null)) },
                    onOpenContact = onOpenContact,
                    onOpenNowPlaying = onOpenNowPlaying,
                    onOpenEarbuds = onOpenEarbuds,
                    requestContacts = requestContacts,
                    modifier = Modifier.quickListPlace({ state.reveal.value }, widthPx, heightPx) { r ->
                        turnInDepth(tilt, quickListDepth(r), widthPx)
                    },
                )
            }
            MainMenu(
                entries = entries,
                scroll = menuScroll,
                edge = menuEdge,
                onOpen = onOpen,
                expandNotifications = expandNotifications,
                // The menu's step back is inside its move, so while it waits hidden on a return
                // its input block covers only where it is drawn, not the quick list beside it.
                modifier = Modifier
                    .gemContent(
                        inner = Modifier.graphicsLayer {
                            val r = state.reveal.value
                            transformOrigin = TransformOrigin(0f, 0.5f)
                            val scale = HomeLayers.menuScale(r)
                            scaleX = scale
                            scaleY = scale
                            translationX = units(HomeLayers.menuShift(r), widthPx)
                            alpha = lerp(1f, 0.6f, r)
                            turnInDepth(tilt, menuDepth(r), widthPx)
                        },
                    )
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
                // the menu scrolls and as the screen turns.
                if (stripShown) {
                    StripPlay(
                        stripState(queuedKind(playing, queued) == Queued.Audio, ongoing, reach),
                        // Placed inside its move, so a hidden button's input block sits on it.
                        Modifier.gemContent(
                            inner = Modifier
                                .offset { IntOffset(0, menuTop() - menuScroll.value + menuEdge.edgeOffset().y.roundToInt()) }
                                .graphicsLayer { turnInDepth(tilt, menuDepth(state.reveal.value), widthPx) },
                        ),
                        alpha = { 1f - state.reveal.value / StripFadeEnd },
                        onClick = stripTap,
                    )
                }
            } else {
                // The quick list's rows in front reach a few units under this, but only with the
                // blank inset past their content, so a touch there closes the list on purpose.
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
    val unit = gemUnits(1f)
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
    edge: OverscrollEffect?,
    onOpen: (Screen, HeroOrigin) -> Unit,
    expandNotifications: () -> Unit,
    modifier: Modifier,
) {
    val palette = LocalPalette.current
    val density = LocalDensity.current
    // Pulling down past the top of the menu opens the notification shade.
    val pull = rememberPullDown(expandNotifications)
    val menuTop = rememberMenuTop()
    val top = with(density) { density.menuTop().toDp() }
    Column(
        modifier
            .fillMaxSize()
            .nestedScroll(pull)
            .verticalScroll(scroll, edge)
            .navigationBarsPadding()
            .padding(top = top, bottom = gemUnits(MenuFoot)),
    ) {
        for (entry in entries) {
            val word = rememberHeroWord(entry.key)
            val source = remember { MutableInteractionSource() }
            val pressed by source.collectIsPressedAsState()
            // The word's glow builds while it is held and dies away once let go.
            val glow = remember { Animatable(0f) }
            LaunchedEffect(pressed) {
                glow.animateTo(if (pressed) 1f else 0f, tween(GemMotion.frames(if (pressed) GlowIn else GlowOut), easing = LinearEasing))
            }
            val line = entry.blocked ?: entry.detail
            // The word and line stand in from the row's start, so the row's touch reaches the strip.
            val wordLeft = gemUnits(WordLeft)
            val lineLeft = gemUnits(WordLeft + LineLeft)
            val lineWidth = gemUnits(LineWidth)
            Layout(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(gemUnits(64f))
                    .combinedClickable(
                        source,
                        indication = null,
                        enabled = entry.blocked == null,
                        onLongClickLabel = entry.hold?.let { "app menu" },
                        onLongClick = entry.hold,
                    ) {
                        entry.action?.invoke()
                        entry.target?.let { onOpen(it, word.origin()) }
                    },
                content = {
                    RowText(
                        entry.label,
                        GemType.Menu,
                        if (entry.blocked == null) palette.text else palette.faint,
                        Modifier
                            .hangFrom(0f, GemType.Menu)
                            // The word's own box, where it hangs in the row, for the header to fly from;
                            // the flying header stands in for it during its transition.
                            .heroWord(word),
                        glow = { glow.value },
                        glowBlur = GlowSpread,
                    )
                    if (line != null) {
                        GemText(line, GemType.MenuLine, Modifier.hangFrom(LineTop, GemType.MenuLine), color = palette.text.copy(alpha = 0.4f))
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
        if (strip.pauses) GemIcon.Pause else GemIcon.Play,
        RoundSpec.Strip,
        modifier.graphicsLayer { this.alpha = alpha() },
        enabled = strip.enabled,
        description = strip.description,
        // The ring's middle 30 units in, though the cell starts at the screen's edge.
        iconOffset = DpOffset(gemUnits(StripPlayShift), gemUnits(0f)),
        onClick = onClick,
    )
}

/** How far right of its cell's middle the strip's play button is drawn, in units. */
private const val StripPlayShift = 4f

/** Blank space above the quick list's first entry in front, in units, before its scale. */
private const val QuickTop = 34f

/** The caption under the cover of what is playing. */
private val NowCaption = GemType.Strong.copy(fontSize = 26.sp, lineHeight = 30.sp)

/** What is playing, as a cover as wide as the quick list with its song under it; a tap opens now playing. */
@Composable
private fun NowPlayingTile(now: Playable, onOpen: () -> Unit) {
    val hold = rememberHold()
    val song = nowPlayingLine(now)
    Column(
        Modifier
            .fillMaxWidth()
            .gemHold(hold, null, onOpen)
            // Spoken as one line saying what it is, not the caption alone.
            .clearAndSetSemantics { contentDescription = "now playing, $song" }
            .padding(horizontal = gemUnits(8f)),
    ) {
        AlbumArt(now.artwork, gemUnits(TileCover))
        RowText(song, NowCaption, LocalPalette.current.text, Modifier.hangFrom(4f, NowCaption), glow = hold::level)
    }
}

/** The width of the quick list's content, and of the cover of what is playing, in units. */
private const val TileCover = 164f

@Composable
private fun QuickList(
    app: GemApp,
    reveal: () -> Float,
    onOpenScreen: (Screen) -> Unit,
    onOpenContact: (Contact) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onOpenEarbuds: () -> Unit,
    requestContacts: () -> Unit,
    modifier: Modifier,
) {
    val playing by app.playback.current.collectAsState()
    val queued by app.playback.queue.collectAsState()
    val playState by app.playback.state.collectAsState()
    val apps by app.apps.apps.collectAsState()
    val notes by NotificationService.notes.collectAsState()
    val places by app.places.places.collectAsState()
    // A pin for a place that is no longer saved would sit unseen with no way to unpin it. A list
    // that could not be read is left alone, so its pins are still there if it reads again.
    LaunchedEffect(places) {
        if (app.places.unreadable) return@LaunchedEffect
        app.prefs.pins.filter { pin -> pin is Pin.Place && places.none { it.id == pin.id } }.forEach(app.prefs::unpin)
    }
    // Followed so the pinned actions are asked again whenever anything about them changes.
    val automationNow by app.automation.updates.collectAsState()
    // A pin for an action that no longer exists goes with it. Each source says Gone only when it
    // is sure: not before its list is read, and not while its list cannot be read.
    LaunchedEffect(automationNow) {
        app.prefs.pins.filter { it is Pin.Action && app.automation.pinned(it) == Pinned.Gone }.forEach(app.prefs::unpin)
    }
    val hidden by app.prefs.hiddenApps.collectAsState()
    val byKey = remember(apps) { apps.associateBy { it.key } }
    val placeIds = remember(places) { places.mapTo(HashSet()) { it.id } }
    val shown = quickList(app.prefs.pins, app.prefs.recents, hidden)
    // A package can have several launcher activities; the first stands for it.
    val byOwner = remember(apps) { apps.asReversed().associateBy { it.owner } }
    val unit = gemUnits(1f)
    val statusBar = WindowInsets.statusBars
    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = gemUnits(RunOut)),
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
        val earbudsOn by app.earbuds.connected.collectAsState()
        val now = playing?.takeIf { queued.isNotEmpty() }
        // Apps with something new, the newest first, each carrying its own notifications.
        val groups = remember(notes, byOwner) { noteGroups(notes).mapNotNull { g -> byOwner[g.owner]?.let { it to g } } }
        val grouped = app.prefs.notesView == NotesView.GroupedByApp
        // The apps opened out in the grouped view, kept only while they have notifications.
        val openApps = remember { mutableStateListOf<String>() }
        LaunchedEffect(groups) { openApps.retainAll(groups.map { it.second.owner }.toSet()) }
        val recents = shown.history.mapNotNull { byKey[it] }
        val folded = app.prefs.homeFolded
        val clock = rememberNow()
        val timeSetting = rememberTimeSetting(clock)
        val todayAhead = rememberTodayAhead(app.calendar, clock, timeSetting)
        val todo by app.todo.collectAsState()
        val todayTasks = rememberTodayTasks(todo, clock, timeSetting)
        // Each part in the owner's order; one with nothing to show is left out, as before.
        for (section in app.prefs.homeOrder) key(section) {
            val fold = section in folded
            val toggle = { app.prefs.toggleHomeFolded(section) }
            when (section) {
                // The connected earbuds, only while connected.
                HomeSection.Earbuds -> if (earbudsOn) {
                    QuickSection("earbuds", fold, null, toggle) { EarbudsQuickRow(app.earbuds, onOpenEarbuds) }
                }
                HomeSection.Playing -> if (now != null) {
                    val heading = if (playState == PlayState.Playing || playState == PlayState.Buffering) "playing" else "paused"
                    QuickSection(heading, fold, null, toggle) { NowPlayingTile(now, onOpenNowPlaying) }
                }
                HomeSection.New -> if (groups.isNotEmpty()) {
                    QuickSection("new", fold, groups.size, toggle) {
                        if (grouped) {
                            GroupedNotes(app, groups, openApps.toSet()) { owner -> if (!openApps.remove(owner)) openApps.add(owner) }
                        } else {
                            for ((entry, group) in groups) AppListRow(app, entry, group.notes)
                        }
                    }
                }
                HomeSection.Pins -> {
                    val drawn = drawnPins(shown.pins, byKey.keys, placeIds) { app.automation.pinned(it) == Pinned.Gone }
                    QuickSection("pins", fold, drawn.size, toggle) {
                        // The hint follows the saved pins, not the drawn ones, so it never shows
                        // while the app list is still loading or a work profile is paused.
                        PinRows(app, drawn, hint = shown.pins.isEmpty(), byKey, notes, onOpenScreen, onOpenContact, requestContacts)
                    }
                }
                HomeSection.History -> if (recents.isNotEmpty()) {
                    QuickSection("history", fold, recents.size, toggle) {
                        for (entry in recents) AppListRow(app, entry, notes[entry.owner])
                    }
                }
                // The next few events still ahead today, then the first few tasks due today or
                // overdue, which open the calendar; folded, it counts all of both.
                HomeSection.Today -> if (todayAhead.isNotEmpty() || todayTasks.isNotEmpty()) {
                    QuickSection("today", fold, todayAhead.size + todayTasks.size, toggle) {
                        for (event in todayAhead.take(TodayRows)) key(event.event.key) {
                            EventRow(event, timeSetting) { app.calendar.open(event.event) }
                        }
                        val today = dateOf(clock, timeSetting)
                        for (task in todayTasks.take(TodayRows)) key("task/" + task.id) {
                            TodayTaskRow(task, timeSetting, today) { onOpenScreen(Screen.Calendar) }
                        }
                    }
                }
            }
        }
    }
}

/** How many of today's events, and of its tasks, the quick list shows. */
private const val TodayRows = 3

/** The pins that draw a row, or, with [hint] (nothing pinned at all), a line saying how to pin something. */
@Composable
private fun PinRows(
    app: GemApp,
    pins: List<Pin>,
    hint: Boolean,
    byKey: Map<String, AppEntry>,
    notes: Map<String, List<Note>>,
    onOpenScreen: (Screen) -> Unit,
    onOpenContact: (Contact) -> Unit,
    requestContacts: () -> Unit,
) {
    val palette = LocalPalette.current
    val overlay = LocalOverlay.current
    val context = LocalContext.current
    val places by app.places.places.collectAsState()
    val nav = rememberNavigation(app, wanted = pins.any { it is Pin.Place || it is Pin.PlaceWay })
    val fired by app.automation.firer.feedback.collectAsState()
    // Read so the pinned actions are asked again whenever anything about them changes.
    app.automation.updates.collectAsState().value
    val shortcuts = rememberPinnedShortcuts(app, pins.filterIsInstance<Pin.Shortcut>())
    // The line in place of pins wraps under the cover beside it, as wide as the cover.
    if (hint) Status("long-press an app, a contact, a place or an action to pin it here", Modifier.width(gemUnits(StatusInset + TileCover)))
    // Offered on Home Assistant lock pins, the likeliest thing tapped at the door.
    val haApp = rememberHaAppEntry(app)
    // Each pin keeps its own state, so removing one never hands its icon to the next.
    for (pin in pins) key(pin.identity) {
        when (pin) {
            is Pin.App -> {
                val entry = byKey[pin.key] ?: continue
                AppListRow(app, entry, notes[entry.owner])
            }
            is Pin.Shortcut -> ShortcutPinRow(app, pin, byKey[pin.appKey], shortcuts)
            is Pin.Method -> MethodPinRow(app, pin, requestContacts)
            is Pin.PlaceWay -> PlaceWayRow(app, pin, nav, listOf(MenuAction("unpin from home") { app.prefs.unpin(pin) }))
            is Pin.ChatLink -> ChatLinkPinRow(app, pin)
            is Pin.Contact -> {
                val contact = Contact(pin.id, pin.lookup, pin.name, starred = false)
                GemRow(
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
                // A tap takes the place's default way; with nothing to take it there the pin
                // stays, greyed, saying why.
                val blocked = nav.blocked(place)
                GemRow(
                    title = place.name,
                    detail = blocked ?: place.address,
                    detailLines = if (blocked != null) AllLines else 2,
                    tone = if (blocked != null) TitleTone.Greyed else TitleTone.Full,
                    leading = { InitialTile(place.name) },
                    onLongClick = unpin,
                    onClick = { nav.go(app, context, place) },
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
                GemRow(
                    title = name,
                    detail = line,
                    tone = if (what is Pinned.Unavailable) TitleTone.Greyed else TitleTone.Full,
                    leading = { InitialTile(name) },
                    onLongClick = {
                        // A firing that failed says why at the top, where the automation page
                        // would have opened its menu; a lock offers Home Assistant's own app.
                        val failed = fired[pin.id]?.takeIf { it.failed }
                        val why = failed?.let { MenuAction("tried to ${it.action?.verb ?: "fire it"}", blocked = it.line, info = true) {} }
                        val lock = pin.id.substringBefore(':') == HA_PROVIDER && pin.id.substringAfter(':').startsWith("${HaDomain.LOCK}.")
                        overlay.show(name, listOfNotNull(why, haApp.takeIf { lock }, MenuAction("unpin from home") { app.prefs.togglePin(pin) }))
                    },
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
}

/** A person's initial on the accent colour, [size] units square, standing in for their picture. */
@Composable
fun InitialTile(name: String, size: Float = RowPicture) {
    Box(Modifier.size(gemUnits(size)).background(LocalPalette.current.accent), contentAlignment = Alignment.Center) {
        GemText(name.trim().take(1).uppercase(), initialType(size), color = Color.White)
    }
}

/**
 * The initial's type on a tile [size] units square: it grows with the tile, so a large picture
 * row's initial fills about as much of its square as a small row's does, rather than sitting
 * small in the middle of it.
 */
internal fun initialType(size: Float): TextStyle = when {
    size >= RowPictureLarge -> GemType.Menu
    size >= IdentityPicture -> GemType.Pivot
    else -> GemType.Item
}
