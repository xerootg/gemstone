package io.github.xerootg.zunelauncher.navigation

import io.github.xerootg.zunelauncher.ui.AllLines
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.apps.launchApp
import io.github.xerootg.zunelauncher.data.Pin
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.ui.LocalOverlay
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.MenuAction
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneScreen

/** Said wherever directions cannot start because no app opens map addresses. */
const val NO_MAPS = "no maps app is installed"

/** Names offered on an empty list; picking one only fills in the name of an ordinary place. */
private val Suggested = listOf("home", "work")

/**
 * The owner's maps apps as the launcher should treat them now. The default is changed in system
 * settings, so it is asked for again each time the launcher comes back to the front, and when
 * the apps change. The maps app is null until the apps list has arrived, and when no maps app is
 * installed; [mapsKnown] tells the two apart. When not [wanted], as on a home list with no place pinned,
 * the system is not asked at all.
 */
@Composable
fun rememberMaps(app: ZuneApp, wanted: Boolean = true): MapsApps {
    val context = LocalContext.current
    val apps by app.apps.apps.collectAsState()
    var resumes by remember { mutableIntStateOf(0) }
    // The first resume follows straight on from the first composition, which has just asked.
    val first = remember { booleanArrayOf(true) }
    LifecycleResumeEffect(Unit) {
        if (first[0]) first[0] = false else resumes++
        onPauseOrDispose { }
    }
    return remember(apps, resumes, wanted) { if (wanted) lookUpMaps(context, apps) else MapsApps(null, emptySet()) }
}

/**
 * Whether the absence of a maps app is known: the apps list arrives a moment after start, and
 * until then nothing is known to be missing, so nothing is greyed.
 */
@Composable
fun mapsKnown(app: ZuneApp): Boolean = app.apps.apps.collectAsState().value.isNotEmpty()

/**
 * Saved places and the apps that take the owner to them. "open maps" opens the owner's maps app
 * where it was left; "navigation apps" chooses the apps the places offer. Each place takes its
 * default way, and holding one offers every way, the choice of default, and edit, move, pin and
 * remove. Places are only handed to the chosen app as the address typed; nothing is looked up
 * and the phone's position is never read.
 */
@Composable
fun NavigationScreen(app: ZuneApp, open: (Screen) -> Unit) {
    val context = LocalContext.current
    val overlay = LocalOverlay.current
    val palette = LocalPalette.current
    val places by app.places.places.collectAsState()
    val nav = rememberNavigation(app)
    val maps = nav.maps
    val missing = maps == null && nav.known

    ZuneScreen("navigation") {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            item(key = "maps") {
                val entry = (maps as? Maps.App)?.entry
                ZuneRow(
                    "open maps",
                    Modifier.zuneItem(0),
                    enabled = !missing,
                    detail = when {
                        missing -> NO_MAPS
                        maps == Maps.Chooser -> "several maps apps and no default: tap to pick one"
                        else -> entry?.label
                    },
                    // A reason or an instruction shows whole.
                    detailLines = if (missing || maps == Maps.Chooser) AllLines else 2,
                    onLongClick = entry?.let { e -> { overlay.show(e.label, listOf(MenuAction("app info") { app.apps.openInfo(e) })) } },
                ) {
                    // The app's own launch screen, so it opens where it was left.
                    when (maps) {
                        is Maps.App -> launchApp(app, maps.entry)
                        Maps.Chooser -> openMapsChooser(context)
                        null -> Unit
                    }
                }
            }
            item(key = "apps") {
                ZuneRow(
                    "navigation apps",
                    Modifier.zuneItem(1),
                    detail = navigationAppsLine(nav.saved != null, nav.chosen.map { it.label }),
                    // It names every app chosen, so it shows whole.
                    detailLines = AllLines,
                ) { open(Screen.NavigationApps) }
            }
            itemsIndexed(places, key = { _, it -> it.id }) { index, place ->
                val pin = Pin.Place(place.id)
                val blocked = nav.blocked(place)
                val menu = {
                    overlay.show(
                        place.name,
                        nav.ways.map { way -> MenuAction(nav.label(way)) { nav.go(app, context, place, way) } } +
                            defaultEntry(nav, place, blocked, { app.places.setWay(place.id, it) }) { overlay.show("default for ${place.name}", it) } +
                            listOf(
                                MenuAction("edit") { open(Screen.PlaceForm(place.id)) },
                                MenuAction("move up", blocked = if (index == 0) "already first" else null) { app.places.move(place.id, -1) },
                                MenuAction("move down", blocked = if (index == places.lastIndex) "already last" else null) { app.places.move(place.id, 1) },
                                MenuAction(if (app.prefs.isPinned(pin)) "unpin from home" else "pin to home") { app.prefs.togglePin(pin) },
                                MenuAction("remove") {
                                    app.prefs.unpin(pin)
                                    app.places.remove(place.id)
                                },
                            ),
                    )
                }
                // With nothing to take it there the place stays, greyed and saying why, and a tap
                // or a hold still offers its menu so it can be changed or removed.
                ZuneRow(
                    place.name,
                    Modifier.zuneItem(index + 2),
                    // The reason alone, as on the home pin: under an address it would be cut off.
                    detail = blocked ?: place.address,
                    detailLines = if (blocked != null) AllLines else 2,
                    titleColor = if (blocked != null) palette.faint else Color.Unspecified,
                    onLongClick = menu,
                ) {
                    if (blocked != null) menu() else nav.go(app, context, place)
                }
            }
            if (places.isEmpty()) {
                itemsIndexed(Suggested, key = { _, it -> "suggest-$it" }) { index, name ->
                    ZuneRow(name, Modifier.zuneItem(index + 2), detail = "tap to give its address", detailLines = AllLines) {
                        open(Screen.PlaceForm(null, name))
                    }
                }
            }
            item(key = "add") {
                ZuneRow(
                    "add a place",
                    Modifier.zuneItem((if (places.isEmpty()) Suggested.size else places.size) + 2),
                    detail = "a name, and an address or coordinates",
                    detailLines = AllLines,
                ) { open(Screen.PlaceForm(null)) }
            }
        }
    }
}

/**
 * The hold menu's entry for [place]'s default way, naming the way a tap takes now. It opens a
 * further menu, through [choose], of every way, each made the default with [setDefault]; the
 * place's stored default stays in place there, greyed. With no way to choose the entry stays
 * too, greyed, saying why.
 */
private fun defaultEntry(
    nav: Navigation,
    place: Place,
    blocked: String?,
    setDefault: (Way) -> Unit,
    choose: (List<MenuAction>) -> Unit,
): MenuAction {
    val current = (nav.tap(place) as? PlaceTap.Go)?.way
    if (current == null) {
        return MenuAction("default way", blocked = blocked ?: "only when a navigation app is chosen") {}
    }
    return MenuAction("default: ${nav.label(current)}") {
        choose(
            defaultChoices(place.way, nav.ways).map { (way, why) ->
                MenuAction(nav.label(way), blocked = why) { setDefault(way) }
            },
        )
    }
}
