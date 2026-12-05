package io.github.xerootg.zunelauncher.home

import io.github.xerootg.zunelauncher.ui.AllLines
import io.github.xerootg.zunelauncher.ui.RowPicture
import io.github.xerootg.zunelauncher.ui.hangFrom
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.graphics.Shadow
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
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
import io.github.xerootg.zunelauncher.ui.SectionLabel
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneText
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.rootRect
import io.github.xerootg.zunelauncher.ui.onCanvas
import kotlinx.coroutines.launch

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
// the full turn. The quick list at the back sits against the left edge, its tiles only 2.4 units
// in, so it sits shallower and slides about 2 units, never past the edge.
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
    // What is playing shows under "music" for as long as anything is queued.
    val musicLine = playing?.takeIf { queued.isNotEmpty() }?.let(::nowPlayingLine)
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
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthPx = constraints.maxWidth.toFloat()
        val stripWidth = maxWidth * (52f / 272f)
        val menuButtonWidth = maxWidth * 0.3f
        val drag = rememberDraggableState { delta ->
            scope.launch { state.reveal.snapTo((state.reveal.value + delta / (widthPx * 0.7f)).coerceIn(0f, 1f)) }
        }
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
            QuickList(
                app = app,
                onOpenScreen = { onOpen(it, HeroOrigin("pin", null)) },
                onOpenContact = onOpenContact,
                onOpenNowPlaying = onOpenNowPlaying,
                onOpenEarbuds = onOpenEarbuds,
                modifier = Modifier
                    .zuneHomeContent()
                    .graphicsLayer {
                        val r = state.reveal.value
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        val scale = lerp(0.3f, 1f, r)
                        scaleX = scale
                        scaleY = scale
                        alpha = lerp(0.6f, 1f, r)
                        turnInDepth(tilt, quickListDepth(r), widthPx)
                    }
                    .padding(end = menuButtonWidth),
            )
            MainMenu(
                entries = entries,
                onOpen = onOpen,
                expandNotifications = expandNotifications,
                modifier = Modifier
                    .zuneHomeContent()
                    .graphicsLayer {
                        val r = state.reveal.value
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        val scale = lerp(1f, 0.5f, r)
                        scaleX = scale
                        scaleY = scale
                        translationX = lerp(0f, widthPx * (190f / 272f), r)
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

// Where the line under a menu word goes, in units from its row's top left.
private const val LineTop = 44f
private const val LineLeft = 8f

@Composable
private fun MainMenu(
    entries: List<MenuEntry>,
    onOpen: (Screen, HeroOrigin) -> Unit,
    expandNotifications: () -> Unit,
    modifier: Modifier,
) {
    val palette = LocalPalette.current
    val transition = LocalTransition.current
    // Pulling down past the top of the menu opens the notification shade.
    val pull = rememberPullDown(expandNotifications)
    Column(
        modifier
            .fillMaxSize()
            .nestedScroll(pull)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(start = zuneUnits(8f), top = zuneUnits(60f), bottom = 48.dp),
    ) {
        for (entry in entries) {
            var bounds by remember { mutableStateOf(Rect.Zero) }
            val source = remember { MutableInteractionSource() }
            val pressed by source.collectIsPressedAsState()
            // The word glows while pressed, and the glow dies away over eight frames.
            val glow by animateFloatAsState(
                if (pressed) 1f else 0f,
                if (pressed) snap() else tween(ZuneMotion.frames(8), easing = LinearEasing),
                label = "glow",
            )
            val line = entry.blocked ?: entry.detail
            val lineInset = zuneUnits(LineLeft)
            Layout(
                modifier = Modifier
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
                    BasicText(
                        entry.label,
                        Modifier
                            .onGloballyPositioned { bounds = it.rootRect() }
                            // The flying header stands in for this word during its transition.
                            .graphicsLayer { alpha = if (transition.phase != Phase.Idle && transition.hiddenHeroKey == entry.key) 0f else 1f },
                        style = ZuneType.Menu.copy(
                            color = if (entry.blocked == null) palette.text else palette.faint,
                            shadow = if (glow > 0f) Shadow(palette.text.copy(alpha = 0.9f * glow), blurRadius = 28f) else null,
                        ).onCanvas(),
                        maxLines = 1,
                    )
                    if (line != null) {
                        ZuneText(line, ZuneType.MenuLine, Modifier.hangFrom(LineTop, ZuneType.MenuLine), color = palette.text.copy(alpha = 0.4f))
                    }
                },
            ) { measurables, constraints ->
                // Every row is the same height and every word sits centred in its row, so the menu
                // keeps one rhythm; the line under a word is fitted in below it without moving it.
                val loose = constraints.copy(minWidth = 0, minHeight = 0)
                val word = measurables[0].measure(loose)
                val lineLeft = lineInset.roundToPx()
                val under = measurables.getOrNull(1)?.measure(loose.copy(maxWidth = (loose.maxWidth - lineLeft).coerceAtLeast(0)))
                val height = constraints.maxHeight
                layout(maxOf(word.width, (under?.width ?: 0) + lineLeft), height) {
                    word.place(0, ((height - word.height) / 2).coerceAtLeast(0))
                    under?.place(lineLeft, 0)
                }
            }
        }
    }
}

@Composable
private fun QuickList(
    app: ZuneApp,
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
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(top = 72.dp, bottom = 48.dp),
    ) {
        // The connected earbuds come first, and only while connected.
        val earbudsOn by app.earbuds.connected.collectAsState()
        if (earbudsOn) {
            EarbudsQuickRow(app.earbuds, onOpenEarbuds)
            Spacer(Modifier.height(zuneUnits(18f)))
        }
        val now = playing
        if (now != null && queued.isNotEmpty()) {
            ZuneRow(
                title = "now playing",
                detail = nowPlayingLine(now),
                leading = { AlbumArt(now.artwork, zuneUnits(RowPicture)) },
                onClick = onOpenNowPlaying,
            )
            Spacer(Modifier.height(zuneUnits(18f)))
        }
        // Apps with something new come first, each carrying its own notification.
        val fresh = remember(notes, byOwner) {
            notes.entries.sortedByDescending { it.value.first().time }.mapNotNull { byOwner[it.key] }
        }
        if (fresh.isNotEmpty()) {
            SectionLabel("new", Modifier.padding(start = zuneUnits(8f), bottom = zuneUnits(4f)))
            for (entry in fresh) AppListRow(app, entry, notes[entry.owner])
            Spacer(Modifier.height(zuneUnits(18f)))
        }
        SectionLabel("pins", Modifier.padding(start = zuneUnits(8f), bottom = zuneUnits(4f)))
        if (shown.pins.isEmpty()) {
            ZuneText(
                "long-press an app, a contact, a place or an action to pin it here",
                ZuneType.Detail,
                Modifier.padding(horizontal = zuneUnits(8f)),
                color = palette.dim,
                maxLines = 3,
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
            Spacer(Modifier.height(zuneUnits(18f)))
            SectionLabel("history", Modifier.padding(start = zuneUnits(8f), bottom = zuneUnits(4f)))
            for (entry in recents) AppListRow(app, entry, notes[entry.owner])
        }
    }
}

@Composable
fun InitialTile(name: String) {
    Box(Modifier.size(zuneUnits(RowPicture)).background(LocalPalette.current.accent), contentAlignment = Alignment.Center) {
        ZuneText(name.trim().take(1).uppercase(), ZuneType.Item, color = Color.White)
    }
}
