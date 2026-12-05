package io.github.xerootg.zunelauncher.automation

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.automation.homeassistant.HA_PROVIDER
import io.github.xerootg.zunelauncher.automation.homeassistant.HaDomain
import io.github.xerootg.zunelauncher.automation.homeassistant.HaEntity
import io.github.xerootg.zunelauncher.automation.homeassistant.HaSource
import io.github.xerootg.zunelauncher.automation.homeassistant.HomeAssistantActions
import io.github.xerootg.zunelauncher.automation.homeassistant.haActionId
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.motion.zunePress
import io.github.xerootg.zunelauncher.music.EmptyLine
import io.github.xerootg.zunelauncher.music.LoadingLine
import io.github.xerootg.zunelauncher.sources.Account
import io.github.xerootg.zunelauncher.ui.LocalOverlay
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.MenuAction
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import kotlinx.coroutines.delay

/** How often lock states are read again while the automation page is in front. */
private const val LOCK_POLL_MS = 4000L

/**
 * Home Assistant's part of the automation page, by [title]: its scenes or its locks while a
 * server is signed in, otherwise a row that leads to signing in. A saved server whose token can
 * no longer be opened signs in again in place.
 */
@Composable
fun HaPage(app: ZuneApp, title: String, focus: String?, open: (Screen) -> Unit, onConfirm: (Confirmation) -> Unit) {
    val ha by app.automation.homeAssistant.collectAsState()
    val accounts by app.sources.accounts.collectAsState()
    val server = ha
    when {
        server != null && title == HaSource.SCENES -> HaSection(app, server, HaDomain.SCENE, focus, open, onConfirm)
        server != null && title == HaSource.LOCKS -> HaSection(app, server, HaDomain.LOCK, focus, open, onConfirm)
        else -> {
            val saved = accounts.firstOrNull { it.kind == Account.HOME_ASSISTANT }
            ZuneRow(
                if (saved == null) "add a home assistant server" else "sign in to ${saved.label} again",
                Modifier.zuneItem(0),
                detail = if (saved == null) "its scenes and door locks show here; tap to sign in" else "its token could not be read on this phone",
            ) { open(Screen.Account(saved?.id, Account.HOME_ASSISTANT)) }
        }
    }
}

/** The plural a section and its lines name its entities by. */
private fun plural(domain: String) = if (domain == HaDomain.LOCK) "locks" else "scenes"

/**
 * One Home Assistant section, scenes or locks: the entities the owner chose, by name in their
 * order, after a row that opens the full choice. Until the owner first chooses, the choice
 * itself is shown here, so a first visit starts by choosing. Scenes fire on a tap. A lock shows
 * its state in words, read when the section opens, after each action, and every few seconds
 * while the launcher is in front (only the chosen locks, one by one); a tap locks it, or opens
 * the confirmation to unlock it. While the server cannot be read, and while the last read is
 * old (the page reopened, the launcher back in front), a lock row says its state is not known
 * and why, instead of the state last read.
 */
@Composable
private fun HaSection(app: ZuneApp, ha: HomeAssistantActions, domain: String, focus: String?, open: (Screen) -> Unit, onConfirm: (Confirmation) -> Unit) {
    val view by ha.view.collectAsState()
    // Followed so a lock under way, and every change to the choice, lays the rows out again.
    val moving by ha.moving.collectAsState()
    app.automation.choices.lists.collectAsState().value
    val chosen = app.automation.choices.chosen(ha.server, domain)
    // Kept for this visit, so switching the first one on does not snatch the choice away.
    var choosing by remember { mutableStateOf(chosen == null) }

    // A read can take until it times out; working the actions out again each second lets a
    // lock state that has grown old while it waits stop being shown.
    var tick by remember { mutableIntStateOf(0) }
    if (domain == HaDomain.LOCK) {
        var inFront by remember { mutableStateOf(false) }
        LifecycleResumeEffect(Unit) {
            inFront = true
            onPauseOrDispose { inFront = false }
        }
        // Each time the page comes to the front everything is read at once, then the chosen
        // locks every few seconds, with a lock opened from a pin that is not on the list.
        val pinnedLock = focus?.removePrefix("$HA_PROVIDER:")?.takeIf { it.startsWith("${HaDomain.LOCK}.") }
        LaunchedEffect(ha, inFront) {
            if (inFront) ha.refresh()
            while (inFront) {
                delay(LOCK_POLL_MS)
                ha.refreshLocks((app.automation.choices.chosen(ha.server, domain).orEmpty().map { it.id } + listOfNotNull(pinnedLock)).distinct())
            }
        }
        LaunchedEffect(inFront) {
            while (inFront) {
                delay(1000L)
                tick++
            }
        }
    } else {
        LaunchedEffect(ha) { ha.refresh() }
    }
    LaunchedEffect(view) {
        view.entities?.let { all -> app.automation.choices.rename(ha.server, domain, all.associate { it.entityId to it.name }) }
    }

    if (choosing) {
        EntityPicker(app, ha, domain, firstUse = true) { choosing = false }
        return
    }
    val list = chosen.orEmpty()
    val overlay = LocalOverlay.current
    val palette = LocalPalette.current
    val focused = list.indexOfFirst { haActionId(it.id) == focus }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = if (focused >= 0) focused + 2 else 0)
    // A pin can outlive the entity's place on this list; opened from it, the entity is shown
    // for this visit just under the choice, so the pin still leads somewhere.
    val visiting = view.entities?.firstOrNull { e -> e.domain == domain && haActionId(e.entityId) == focus && list.none { it.id == e.entityId } }
    // Worked out here rather than in each row, so a row is laid out again when its action
    // changes with the clock and not only when the view does.
    val actions = remember(view, list, tick, moving) {
        (view.entities.orEmpty().filter { e -> e.entityId == visiting?.entityId || list.any { it.id == e.entityId } }).associate { it.entityId to ha.actionOf(it) }
    }
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
        item(key = "problem") {
            // Tapping the line asks the server again at once.
            view.problem?.let { EmptyLine(it, Modifier.zunePress(highlight = palette.text) { ha.refreshLater(app) }) }
        }
        item(key = "choose") {
            ZuneRow(
                "choose ${plural(domain)}",
                Modifier.zuneItem(0),
                detail = if (list.isEmpty()) "none shown yet: tap to choose" else "${list.size} shown: tap to choose which, and their order",
            ) { open(Screen.AutomationChoose(domain)) }
        }
        val visitingAction = visiting?.let { actions[it.entityId] }
        if (visitingAction != null) {
            item(key = "visiting") {
                val action = visitingAction
                ActionRow(app, action, Modifier.zuneItem(1), action.state ?: action.kind, listOf(pinEntry(app, action)), onConfirm)
            }
        }
        itemsIndexed(list, key = { _, it -> it.id }) { index, picked ->
            val action = actions[picked.id]
            val moves = moveEntries(index, list.size) { app.automation.choices.move(ha.server, domain, picked.id, it) }
            val hide = MenuAction("take off this list") { app.automation.choices.toggle(ha.server, domain, picked, on = false) }
            if (action == null) {
                // Not reported: not read yet, the server out of reach, or gone from it.
                val line = when {
                    !view.read -> view.problem ?: "reading…"
                    view.problem != null -> view.problem
                    else -> HomeAssistantActions.GONE
                }
                ZuneRow(
                    picked.name,
                    Modifier.zuneItem(index + 1),
                    detail = line,
                    titleColor = palette.faint,
                    onLongClick = { overlay.show(picked.name, moves + hide) },
                ) { overlay.show(picked.name, moves + hide) }
            } else {
                // Every row keeps a line under it, so a short "done" coming and going moves nothing
                // below; only a failure too long for one line makes the row taller.
                ActionRow(app, action, Modifier.zuneItem(index + 1), action.state ?: action.kind, moves + pinEntry(app, action) + hide, onConfirm)
            }
        }
    }
}

/** Reads the server again in the background; for a tap on a line saying it could not be read. */
private fun HomeAssistantActions.refreshLater(app: ZuneApp) = app.automation.launch { refresh() }

/** The full choice of scenes or locks, on a page of its own. */
@Composable
fun HaChooseScreen(app: ZuneApp, domain: String) {
    val ha by app.automation.homeAssistant.collectAsState()
    ZuneScreen("choose ${plural(domain)}") {
        val server = ha ?: return@ZuneScreen EmptyLine("no home assistant server is signed in")
        LaunchedEffect(server) { server.refresh() }
        EntityPicker(app, server, domain, firstUse = false, onDone = null)
    }
}

/**
 * Every scene (or lock) the server reports, each switched on or off for the automation page:
 * those on first, in the owner's order, then the rest by name. Tapping switches one; holding
 * one that is on offers to move it. One the owner chose that the server no longer reports is
 * listed too, so it can be switched off. On [firstUse] a row at the end goes on to the list.
 */
@Composable
private fun EntityPicker(app: ZuneApp, ha: HomeAssistantActions, domain: String, firstUse: Boolean, onDone: (() -> Unit)?) {
    val view by ha.view.collectAsState()
    app.automation.choices.lists.collectAsState().value
    val chosen = app.automation.choices.chosen(ha.server, domain).orEmpty()
    val palette = LocalPalette.current
    val overlay = LocalOverlay.current
    val reported = view.entities.orEmpty().filter { it.domain == domain }
    val byId = reported.associateBy(HaEntity::entityId)
    val rows = chosen.map { it to true } +
        reported.filter { e -> chosen.none { it.id == e.entityId } }.sortedBy { it.name.lowercase() }.map { Chosen(it.entityId, it.name) to false }
    val words = plural(domain)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
        item(key = "about") {
            EmptyLine(
                if (firstUse) "choose the $words to show here: tap one to switch it on" else "$words switched on show on the automation page, in this order; hold one to move it",
                color = palette.dim,
            )
        }
        item(key = "state") {
            when {
                view.problem != null -> EmptyLine(view.problem.orEmpty(), Modifier.zunePress(highlight = palette.text) { ha.refreshLater(app) })
                !view.read -> LoadingLine()
                rows.isEmpty() -> EmptyLine("the server reports no $words")
            }
        }
        itemsIndexed(rows, key = { _, it -> it.first.id }) { index, (entity, on) ->
            val gone = view.read && entity.id !in byId
            ZuneRow(
                entity.name,
                Modifier.zuneItem(index),
                detail = (if (on) "on" else "off") + if (gone) " · ${HomeAssistantActions.GONE}" else "",
                titleColor = if (on) palette.accent else Color.Unspecified,
                onLongClick = if (on) {
                    { overlay.show(entity.name, moveEntries(index, chosen.size) { app.automation.choices.move(ha.server, domain, entity.id, it) }) }
                } else {
                    null
                },
            ) {
                app.automation.choices.toggle(ha.server, domain, byId[entity.id]?.let { Chosen(it.entityId, it.name) } ?: entity, !on)
            }
        }
        if (onDone != null) {
            item(key = "done") {
                ZuneRow("done choosing", Modifier.zuneItem(rows.size), detail = "show the $words switched on", onClick = onDone)
            }
        }
    }
}
