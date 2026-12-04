package io.github.xerootg.zunelauncher.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.apps.AppIcon
import io.github.xerootg.zunelauncher.apps.appActions
import io.github.xerootg.zunelauncher.apps.launchApp
import io.github.xerootg.zunelauncher.data.Contact
import io.github.xerootg.zunelauncher.data.Pin
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.LocalTransition
import io.github.xerootg.zunelauncher.motion.Phase
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.motion.zunePress
import io.github.xerootg.zunelauncher.ui.LocalOverlay
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.MenuAction
import io.github.xerootg.zunelauncher.ui.SectionLabel
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneText
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.rootRect
import kotlinx.coroutines.launch

/** 0 = main menu in front, 1 = quick list in front. */
class HomeState {
    val reveal = Animatable(0f)

    suspend fun open() {
        reveal.animateTo(1f, spring(dampingRatio = 0.85f, stiffness = 260f))
    }

    suspend fun close() {
        reveal.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 260f))
    }
}

private class MenuEntry(
    val key: String,
    val label: String,
    /** Why the entry cannot be used yet; null when it works. */
    val blocked: String? = null,
    val target: Screen? = null,
    val action: (() -> Unit)? = null,
)

private const val NextBuild = "arrives in the next build"

@Composable
fun HomeScreen(
    app: ZuneApp,
    state: HomeState,
    onOpen: (Screen, HeroOrigin) -> Unit,
    onOpenContact: (Contact) -> Unit,
    expandNotifications: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val entries = remember {
        listOf(
            MenuEntry("music", "music", blocked = NextBuild),
            MenuEntry("videos", "videos", blocked = NextBuild),
            MenuEntry("podcasts", "podcasts", blocked = NextBuild),
            MenuEntry("contacts", "contacts", target = Screen.Contacts),
            MenuEntry("phone", "phone", action = { app.contacts.dial(null) }),
            MenuEntry("apps", "apps", target = Screen.Apps),
            MenuEntry("settings", "settings", target = Screen.Settings),
        )
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthPx = constraints.maxWidth.toFloat()
        val stripWidth = maxWidth * 0.3f
        val menuButtonWidth = maxWidth * 0.36f
        val drag = rememberDraggableState { delta ->
            scope.launch { state.reveal.snapTo((state.reveal.value + delta / (widthPx * 0.6f)).coerceIn(0f, 1f)) }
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
                onOpenContact = onOpenContact,
                modifier = Modifier
                    .zuneItem(0)
                    .graphicsLayer {
                        val r = state.reveal.value
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        val scale = lerp(0.3f, 1f, r)
                        scaleX = scale
                        scaleY = scale
                        alpha = lerp(0.45f, 1f, r)
                    }
                    .padding(end = stripWidth),
            )
            MainMenu(
                entries = entries,
                onOpen = onOpen,
                expandNotifications = expandNotifications,
                modifier = Modifier
                    .graphicsLayer {
                        val r = state.reveal.value
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        val scale = lerp(1f, 0.42f, r)
                        scaleX = scale
                        scaleY = scale
                        translationX = lerp(0f, widthPx * 0.62f, r)
                        alpha = lerp(1f, 0.4f, r)
                    }
                    .padding(start = stripWidth),
            )
            // Whichever layer is in the background acts as one big button that brings it forward.
            val quiet = remember { MutableInteractionSource() }
            if (state.reveal.value < 0.5f) {
                Box(Modifier.fillMaxHeight().width(stripWidth).clickable(quiet, indication = null) { scope.launch { state.open() } })
            } else {
                Box(
                    Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(menuButtonWidth)
                        .clickable(quiet, indication = null) { scope.launch { state.close() } },
                )
            }
        }
    }
}

@Composable
private fun MainMenu(
    entries: List<MenuEntry>,
    onOpen: (Screen, HeroOrigin) -> Unit,
    expandNotifications: () -> Unit,
    modifier: Modifier,
) {
    val palette = LocalPalette.current
    val transition = LocalTransition.current
    val pullThreshold = with(LocalDensity.current) { 90.dp.toPx() }
    // Pulling down past the top of the menu opens the notification shade.
    val pull = remember {
        object : NestedScrollConnection {
            var pulled = 0f
            var fired = false

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    pulled += available.y
                    if (!fired && pulled > pullThreshold) {
                        fired = true
                        expandNotifications()
                    }
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                pulled = 0f
                fired = false
                return Velocity.Zero
            }
        }
    }
    Column(
        modifier
            .fillMaxSize()
            .nestedScroll(pull)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(top = 72.dp, bottom = 48.dp),
    ) {
        entries.forEachIndexed { index, entry ->
            var bounds by remember { mutableStateOf(Rect.Zero) }
            Column(
                Modifier
                    .zuneItem(index)
                    .zunePress(enabled = entry.blocked == null) {
                        entry.action?.invoke()
                        entry.target?.let { onOpen(it, HeroOrigin(entry.key, bounds)) }
                    },
            ) {
                ZuneText(
                    entry.label,
                    ZuneType.Menu,
                    Modifier
                        .onGloballyPositioned { bounds = it.rootRect() }
                        // The flying header stands in for this word during its transition.
                        .graphicsLayer { alpha = if (transition.phase != Phase.Idle && transition.hiddenHeroKey == entry.key) 0f else 1f },
                    color = if (entry.blocked == null) palette.text else palette.faint,
                )
                if (entry.blocked != null) {
                    ZuneText(entry.blocked, ZuneType.Detail, Modifier.padding(start = 4.dp, bottom = 6.dp), color = palette.dim)
                }
            }
        }
    }
}

@Composable
private fun QuickList(app: ZuneApp, onOpenContact: (Contact) -> Unit, modifier: Modifier) {
    val palette = LocalPalette.current
    val overlay = LocalOverlay.current
    val apps by app.apps.apps.collectAsState()
    val byKey = remember(apps) { apps.associateBy { it.key } }
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(top = 72.dp, bottom = 48.dp),
    ) {
        SectionLabel("pins", Modifier.padding(start = 24.dp, bottom = 6.dp))
        if (app.prefs.pins.isEmpty()) {
            ZuneText(
                "long-press an app or a contact to pin it here",
                ZuneType.Detail,
                Modifier.padding(horizontal = 24.dp),
                color = palette.dim,
                maxLines = 3,
            )
        }
        for (pin in app.prefs.pins) {
            when (pin) {
                is Pin.App -> {
                    val entry = byKey[pin.key] ?: continue
                    ZuneRow(
                        title = entry.label,
                        leading = { AppIcon(app.apps, entry) },
                        onLongClick = { appActions(app, overlay, entry) },
                        onClick = { launchApp(app, entry) },
                    )
                }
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
            }
        }
        val recents = app.prefs.recents.mapNotNull { byKey[it] }
        if (recents.isNotEmpty()) {
            Spacer(Modifier.height(28.dp))
            SectionLabel("history", Modifier.padding(start = 24.dp, bottom = 6.dp))
            for (entry in recents) {
                ZuneRow(
                    title = entry.label,
                    leading = { AppIcon(app.apps, entry) },
                    onLongClick = { appActions(app, overlay, entry) },
                    onClick = { launchApp(app, entry) },
                )
            }
        }
    }
}

@Composable
fun InitialTile(name: String) {
    Box(Modifier.size(44.dp).background(LocalPalette.current.accent), contentAlignment = Alignment.Center) {
        ZuneText(name.trim().take(1).uppercase(), ZuneType.Item, color = Color.White)
    }
}
