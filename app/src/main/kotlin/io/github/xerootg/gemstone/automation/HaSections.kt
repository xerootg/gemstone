package io.github.xerootg.gemstone.automation

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.xerootg.gemstone.settings.AddServer
import io.github.xerootg.gemstone.ui.SettingLink
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.automation.homeassistant.HA_PROVIDER
import io.github.xerootg.gemstone.automation.homeassistant.HaApp
import io.github.xerootg.gemstone.automation.homeassistant.HaDomain
import io.github.xerootg.gemstone.automation.homeassistant.HaEntity
import io.github.xerootg.gemstone.automation.homeassistant.HaSource
import io.github.xerootg.gemstone.automation.homeassistant.Way
import io.github.xerootg.gemstone.automation.homeassistant.HomeAssistantActions
import io.github.xerootg.gemstone.automation.homeassistant.haActionId
import io.github.xerootg.gemstone.motion.gemPress
import io.github.xerootg.gemstone.ui.SettingRow
import io.github.xerootg.gemstone.sources.Account
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.MenuAction
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.Status
import io.github.xerootg.gemstone.ui.Explain
import io.github.xerootg.gemstone.ui.waiting
import io.github.xerootg.gemstone.ui.TitleTone
import io.github.xerootg.gemstone.ui.chosen
import io.github.xerootg.gemstone.ui.onOffLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** How often lock states are read again while the automation page is in front. */
private const val LOCK_POLL_MS = 4000L

/**
 * Home Assistant's part of the automation page, by [title]: the chosen scenes or locks of the
 * signed-in server. A section is only there while one is, so the line for none is only seen
 * for the moment a sign-out takes to reach the page.
 */
@Composable
fun HaPage(app: GemApp, title: String, focus: String?, open: (Screen) -> Unit, onConfirm: (Confirmation) -> Unit) {
    val ha by app.automation.homeAssistant.collectAsState()
    val server = ha ?: return Status(NOT_SIGNED_IN)
    HaSection(app, server, if (title == HaSource.LOCKS) HaDomain.LOCK else HaDomain.SCENE, focus, open, onConfirm)
}

private const val NOT_SIGNED_IN = "no home assistant server is signed in"

/** The plural a section and its lines name its entities by. */
private fun plural(domain: String) = if (domain == HaDomain.LOCK) "locks" else "scenes"

/**
 * One Home Assistant section, scenes or locks: the entities the owner chose in settings, by name
 * in their order, shown at once from what the server last reported, network or not. Holding one
 * offers pin to home and the way to its choice in settings, and on a lock, Home Assistant's own
 * app. Scenes fire on a tap. A lock shows its state in words, read when the section opens, after
 * each action, and every few seconds while the launcher is in front (only the chosen locks, one
 * by one); a tap locks it, or opens the confirmation to unlock it. While the server cannot be
 * read, and while the last read is old (the page reopened, the launcher back in front), a lock
 * row marks its state as last known, with how long ago, and the line above the rows says why.
 */
@Composable
private fun HaSection(app: GemApp, ha: HomeAssistantActions, domain: String, focus: String?, open: (Screen) -> Unit, onConfirm: (Confirmation) -> Unit) {
    val view by ha.view.collectAsState()
    // Followed so a lock under way, and every change to the choice, lays the rows out again.
    val moving by ha.moving.collectAsState()
    app.automation.choices.lists.collectAsState().value
    val chosen = app.automation.choices.chosen(ha.server, domain)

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

    val list = chosen.orEmpty()
    val overlay = LocalOverlay.current
    val palette = LocalPalette.current
    val toSettings = settingsEntry(open, Screen.AutomationChoose(domain))
    val appEntry = rememberHaAppEntry(app)
    fun menuOf(action: AutomationAction) = listOfNotNull(pinEntry(app, action), toSettings, appEntry.takeIf { domain == HaDomain.LOCK })
    val focused = list.indexOfFirst { haActionId(it.id) == focus }
    // Past the line for a problem, which is always an item even when empty.
    val state = rememberLazyListState(initialFirstVisibleItemIndex = if (focused >= 0) focused + 1 else 0)
    // A pin can outlive the entity's place on this list; opened from it, the entity is shown
    // for this visit at the top, so the pin still leads somewhere.
    val visiting = view.entities?.firstOrNull { e -> e.domain == domain && haActionId(e.entityId) == focus && list.none { it.id == e.entityId } }
    // Worked out here rather than in each row, so a row is laid out again when its action
    // changes with the clock and not only when the view does.
    val actions = remember(view, list, tick, moving) {
        (view.entities.orEmpty().filter { e -> e.entityId == visiting?.entityId || list.any { it.id == e.entityId } }).associate { it.entityId to ha.actionOf(it) }
    }
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
        item(key = "problem") {
            // Tapping the line asks the server again at once.
            view.problem?.let { Status(it, Modifier.gemPress(highlight = palette.text) { ha.refreshLater(app) }) }
        }
        val visitingAction = visiting?.let { actions[it.entityId] }
        // Opened from a pin to an entity that is not chosen, with nothing chosen beside it, the
        // section would otherwise be blank while the server is read, and after a read without it.
        val pinnedHere = focus?.removePrefix("$HA_PROVIDER:")?.startsWith("$domain.") == true
        if (list.isEmpty() && visitingAction == null && pinnedHere && view.problem == null) {
            item(key = "pinned") { if (view.read) Status(HomeAssistantActions.GONE) else Status("loading", busy = true) }
        }
        if (visitingAction != null) {
            item(key = "visiting") {
                val action = visitingAction
                ActionRow(app, action, action.state ?: action.kind, menuOf(action), onConfirm)
            }
        }
        items(list, key = { it.id }) { picked ->
            val action = actions[picked.id]
            if (action == null) {
                // Not reported: not read yet, the server out of reach, or gone from it. With
                // nothing to use, a tap goes straight to its choice; the hold menu says the same.
                val line = when {
                    !view.read -> view.problem ?: waiting(HomeAssistantActions.READING)
                    view.problem != null -> view.problem
                    else -> HomeAssistantActions.GONE
                }
                GemRow(
                    picked.name,
                    detail = line,
                    tone = TitleTone.Greyed,
                    onLongClick = { overlay.show(picked.name, listOfNotNull(toSettings, appEntry.takeIf { domain == HaDomain.LOCK })) },
                ) { open(Screen.AutomationChoose(domain)) }
            } else {
                // Every row keeps a line under it, so a short "done" coming and going moves nothing
                // below; only a failure too long for one line makes the row taller.
                ActionRow(app, action, action.state ?: action.kind, menuOf(action), onConfirm)
            }
        }
    }
}

/**
 * Home Assistant in settings, automation: the server and how it is doing (a tap changes its
 * sign-in, holding it offers sign out), or a row to sign in to one; then choose scenes and
 * choose locks, greyed while no server can be used. The server is the one account the media
 * sources page lists too, so there is only ever one of it.
 */
@Composable
fun HomeAssistantSettings(app: GemApp, open: (Screen, HeroOrigin?) -> Unit) {
    val ha by app.automation.homeAssistant.collectAsState()
    val status by app.automation.homeAssistantStatus.collectAsState()
    val accounts by app.sources.accounts.collectAsState()
    app.automation.choices.lists.collectAsState().value
    val overlay = LocalOverlay.current
    val server = ha
    val view = server?.view?.collectAsState()?.value
    val lastWay = server?.lastWay?.collectAsState()?.value
    // Read once each time the page opens, so the line under the server says how it is now.
    LaunchedEffect(server) { server?.refresh() }
    val saved = accounts.firstOrNull { it.kind == Account.HOME_ASSISTANT }
    if (saved == null) {
        SettingLink("sign in to a server", title = AddServer, detail = "for its scenes and door locks on the automation page") {
            open(Screen.Account(null, Account.HOME_ASSISTANT), it)
        }
    } else {
        val state = when {
            status == Automation.HaStatus.FAILED -> "its token could not be read on this phone: tap to sign in again"
            status == Automation.HaStatus.BAD_ADDRESS -> "its saved address could not be read: tap to sign in again"
            server == null || view == null -> null
            view.problem != null -> view.problem
            !view.read -> null
            saved.homeAddress.isEmpty() -> "signed in"
            // With two addresses, which one answered last.
            else -> when (lastWay?.takeIf { !it.failed }?.way) {
                Way.HOME -> "signed in, reached at home"
                Way.OUTSIDE -> "signed in, reached from outside"
                null -> "signed in"
            }
        }
        val about = saved.summary(null)
        SettingLink(
            saved.label,
            key = saved.id,
            // No state yet is a read still on its way.
            detail = if (state == null) waiting("$about · ${HomeAssistantActions.READING}") else "$about · $state",
            onLongClick = { overlay.show(saved.label, listOf(MenuAction("sign out") { app.sources.remove(saved.id) })) },
            holdLabel = "sign out",
        ) { open(Screen.Account(saved.id, Account.HOME_ASSISTANT), it) }
    }
    for (domain in listOf(HaDomain.SCENE, HaDomain.LOCK)) {
        val count = server?.let { app.automation.choices.chosen(it.server, domain).orEmpty().size } ?: 0
        SettingLink(
            "choose ${plural(domain)}",
            detail = when {
                server == null -> null
                count == 0 -> "none shown yet: tap to choose"
                else -> "$count shown on the automation page: tap to choose which, and their order"
            },
            blocked = when {
                server != null -> null
                saved != null && status == Automation.HaStatus.BUILDING -> waiting("waiting for the server…")
                saved != null -> "home assistant cannot be used right now: see the server above"
                else -> "sign in to a home assistant server first"
            },
        ) { open(Screen.AutomationChoose(domain), it) }
    }
}

/**
 * The entry that opens Home Assistant's own app, the way round when the launcher cannot reach the
 * server; greyed, saying so, while the app is not installed.
 */
fun haAppEntry(app: GemApp) = MenuAction("open home assistant app", blocked = HaApp.NOT_INSTALLED.takeUnless { app.automation.haApp.installed() }) {
    app.automation.haApp.open()
}

/**
 * [haAppEntry] for a hold menu, looked up off the main thread rather than with every row drawn,
 * and again each time the launcher comes back to the front, since the app may have been
 * installed or removed meanwhile. Null for the moment before the first lookup ends.
 */
@Composable
fun rememberHaAppEntry(app: GemApp): MenuAction? {
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumed++
        onPauseOrDispose {}
    }
    val entry by produceState<MenuAction?>(null, resumed) { value = withContext(Dispatchers.IO) { haAppEntry(app) } }
    return entry
}

/** Reads the server again in the background; for a tap on a line saying it could not be read. */
private fun HomeAssistantActions.refreshLater(app: GemApp) = app.automation.launch { refresh() }

/** The full choice of scenes or locks, on a page of its own, opened from settings, automation. */
@Composable
fun HaChooseScreen(app: GemApp, domain: String) {
    val ha by app.automation.homeAssistant.collectAsState()
    GemScreen("choose ${plural(domain)}") {
        val server = ha ?: return@GemScreen Status(NOT_SIGNED_IN)
        LaunchedEffect(server) { server.refresh() }
        EntityPicker(app, server, domain)
    }
}

/**
 * Every scene (or lock) the server reports, each switched on or off for the automation page:
 * those on first, in the owner's order, then the rest by name. Tapping switches one; holding
 * one that is on offers to move it. One the owner chose that the server no longer reports is
 * listed too, so it can be switched off.
 */
@Composable
private fun EntityPicker(app: GemApp, ha: HomeAssistantActions, domain: String) {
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
            Explain("$words switched on show on the automation page, in this order; tap one to switch it, hold one to move it", form = true)
        }
        item(key = "state") {
            when {
                view.problem != null -> Status(view.problem.orEmpty(), Modifier.gemPress(highlight = palette.text) { ha.refreshLater(app) })
                !view.read -> Status("loading", busy = true)
                rows.isEmpty() -> Status("the server reports no $words")
            }
        }
        itemsIndexed(rows, key = { _, it -> it.first.id }) { index, (entity, on) ->
            val gone = view.read && entity.id !in byId
            GemRow(
                entity.name,
                Modifier.chosen(on),
                detail = onOffLine(on, HomeAssistantActions.GONE.takeIf { gone }),
                onLongClick = if (on) {
                    { overlay.show(entity.name, moveEntries(index, chosen.size) { app.automation.choices.move(ha.server, domain, entity.id, it) }) }
                } else {
                    null
                },
            ) {
                app.automation.choices.toggle(ha.server, domain, byId[entity.id]?.let { Chosen(it.entityId, it.name) } ?: entity, !on)
            }
        }
    }
}
