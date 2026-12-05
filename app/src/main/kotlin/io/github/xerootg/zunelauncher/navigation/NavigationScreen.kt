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
 * The owner's maps app as the launcher should treat it now. The default is changed in system
 * settings, so it is asked for again each time the launcher comes back to the front, and when
 * the apps change. Null until the apps list has arrived, and when no maps app is installed;
 * [mapsKnown] tells the two apart. When not [wanted], as on a home list with no place pinned,
 * the system is not asked at all.
 */
@Composable
fun rememberMaps(app: ZuneApp, wanted: Boolean = true): Maps? {
    val context = LocalContext.current
    val apps by app.apps.apps.collectAsState()
    var resumes by remember { mutableIntStateOf(0) }
    // The first resume follows straight on from the first composition, which has just asked.
    val first = remember { booleanArrayOf(true) }
    LifecycleResumeEffect(Unit) {
        if (first[0]) first[0] = false else resumes++
        onPauseOrDispose { }
    }
    return remember(apps, resumes, wanted) { if (wanted) defaultMaps(context, apps) else null }
}

/**
 * Whether the absence of a maps app is known: the apps list arrives a moment after start, and
 * until then nothing is known to be missing, so nothing is greyed.
 */
@Composable
fun mapsKnown(app: ZuneApp): Boolean = app.apps.apps.collectAsState().value.isNotEmpty()

/**
 * Saved places and the maps app. "open maps" opens the owner's maps app where it was left; each
 * place starts directions to it there, and holding one offers edit, move, pin and remove. Places
 * are only handed to the maps app as the address typed; nothing is looked up and the phone's
 * position is never read.
 */
@Composable
fun NavigationScreen(app: ZuneApp, open: (Screen) -> Unit) {
    val context = LocalContext.current
    val overlay = LocalOverlay.current
    val palette = LocalPalette.current
    val places by app.places.places.collectAsState()
    val maps = rememberMaps(app)
    val missing = maps == null && mapsKnown(app)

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
            itemsIndexed(places, key = { _, it -> it.id }) { index, place ->
                val pin = Pin.Place(place.id)
                val menu = {
                    overlay.show(
                        place.name,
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
                // With no maps app the place stays, greyed and saying why, and a tap or a hold
                // still offers its menu so it can be changed or removed.
                ZuneRow(
                    place.name,
                    Modifier.zuneItem(index + 1),
                    // The reason alone, as on the home pin: under an address it would be cut off.
                    detail = if (missing) NO_MAPS else place.address,
                    detailLines = if (missing) AllLines else 2,
                    titleColor = if (missing) palette.faint else Color.Unspecified,
                    onLongClick = menu,
                ) {
                    when (maps) {
                        null -> if (missing) menu()
                        else -> startDirections(context, maps, place)
                    }
                }
            }
            if (places.isEmpty()) {
                itemsIndexed(Suggested, key = { _, it -> "suggest-$it" }) { index, name ->
                    ZuneRow(name, Modifier.zuneItem(index + 1), detail = "tap to give its address", detailLines = AllLines) {
                        open(Screen.PlaceForm(null, name))
                    }
                }
            }
            item(key = "add") {
                ZuneRow(
                    "add a place",
                    Modifier.zuneItem((if (places.isEmpty()) Suggested.size else places.size) + 1),
                    detail = "a name, and an address or coordinates",
                    detailLines = AllLines,
                ) { open(Screen.PlaceForm(null)) }
            }
        }
    }
}
