package io.github.xerootg.gemstone.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.apps.AppIcon
import io.github.xerootg.gemstone.apps.pinAction
import io.github.xerootg.gemstone.contacts.AppPresence
import io.github.xerootg.gemstone.data.Pin
import io.github.xerootg.gemstone.home.InitialTile
import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.BadgeShare
import io.github.xerootg.gemstone.ui.Badged
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.MenuAction
import io.github.xerootg.gemstone.ui.OverlayState
import io.github.xerootg.gemstone.ui.RowPicture
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.rememberReturns

/**
 * A place taken one chosen way, on home or the navigation page: the place and the mode ("work ·
 * transit"), the way under it, the place's initial with the app's icon on its corner. A tap goes
 * straight that way. One whose place was removed or whose app is gone stays, greyed, with a line
 * saying why, and a tap then opens its menu of [actions], as a hold always does. One whose app is
 * only turned off says it opens once the app is on again, and one whose app the phone has not yet
 * been asked about says it is checking; a tap on either looks again rather than offering
 * removal. A screen reader hears the name and the line as words, and what a tap will do.
 */
@Composable
fun PlaceWayRow(app: GemApp, pin: Pin.PlaceWay, nav: Navigation, actions: List<MenuAction>, modifier: Modifier = Modifier) {
    val overlay = LocalOverlay.current
    val palette = LocalPalette.current
    val context = LocalContext.current
    val places by app.places.places.collectAsState()
    val returns = rememberReturns()
    var tries by remember(pin) { mutableIntStateOf(0) }
    // An app turned off, or one with no entry in the apps list, is missing from the list just as
    // an uninstalled one is, so only the phone can tell them apart; it is asked only for an app
    // missing from the list, and asked again on a return to the front or a tap, as the owner may
    // have turned it on meanwhile. Each lookup starts unresolved, and the row says it is
    // checking: a kept answer from the last one would show a turned-off app as uninstalled, and
    // offer removal, until the phone answers again.
    val missing = nav.known && nav.entry(pin.pkg) == null
    val presence by key(pin.pkg, missing, nav.installed, returns, tries) {
        produceState<AppPresence?>(null) {
            value = if (missing) app.contactApps.presence(pin.pkg) else AppPresence.Ready
        }
    }
    val state = nav.state(pin, places, app.places.unreadable, presence)
    val ready = state as? WayPinState.Ready
    val entry = nav.entry(pin.pkg)
    val appName = entry?.label ?: pin.appName
    val placeName = ready?.place?.name ?: pin.placeName
    val title = wayPinTitle(placeName, pin.mode, appName)
    val blocked = wayPinLine(state, pin)
    val line = blocked ?: ready?.let { wayLabel(it.way.mode, appName) }
    val menu = { overlay.show(title, actions) }
    GemRow(
        title = title,
        modifier = modifier,
        detail = line,
        detailLines = if (blocked != null) AllLines else 2,
        titleColor = if (blocked != null) palette.faint else Color.Unspecified,
        leading = {
            Badged(RowPicture, { InitialTile(placeName) }, entry?.takeIf { app.prefs.showIcons }?.let { { AppIcon(app.apps, it, gemUnits(RowPicture * BadgeShare)) } })
        },
        onLongClick = menu,
        description = wayPinDescription(placeName, pin.mode, appName, line),
        clickLabel = when {
            ready != null -> "go"
            state == WayPinState.AppOff -> "try again"
            state == WayPinState.Checking -> "check again"
            else -> "show options"
        },
        onClick = {
            when {
                ready != null -> nav.go(app, context, ready.place, ready.way)
                // Neither says the pin is done with, so a tap asks the phone again rather than
                // offering removal; the row shows the fresh answer when it comes.
                state == WayPinState.AppOff || state == WayPinState.Checking -> tries++
                else -> menu()
            }
        },
    )
}

/**
 * Changes the name and address of the saved place [id], and the name every pin of it by a chosen
 * way keeps, on home and on the navigation page together, so one whose place is later removed is
 * named as the owner last knew it.
 */
fun editPlace(app: GemApp, id: String, name: String, address: String) {
    app.places.edit(id, name, address)
    app.prefs.updatePins { renamedPin(it, id, name.trim()) }
}

/**
 * The hold menu's entry offering [place] by each of [nav]'s ways, to pin to home or add to the
 * navigation page, apart from its default. With no way to offer it stays, greyed, saying why:
 * [blocked], the place's own reason, or that no app is chosen.
 */
fun wayChoicesEntry(app: GemApp, overlay: OverlayState, nav: Navigation, place: Place, blocked: String?): MenuAction {
    if (nav.ways.isEmpty()) return MenuAction("pin or add a way", blocked = blocked ?: "only when a navigation app is chosen") {}
    return MenuAction("pin or add a way") {
        overlay.show(
            place.name,
            nav.ways.map { way ->
                val pin = wayPin(place, way, nav.entry(way)?.label ?: way.pkg)
                MenuAction(wayChoiceLabel(nav.label(way), app.prefs.isPinned(pin), app.places.hasQuickWay(pin))) {
                    showWayChoices(app, overlay, nav, place, way)
                }
            },
        )
    }
}

/**
 * The menu for [place] by [way]: pin it to home, and add it to the navigation page, or undo either.
 * Its title names the place [shownName], as a name being edited reads before it is saved.
 */
fun showWayChoices(app: GemApp, overlay: OverlayState, nav: Navigation, place: Place, way: Way, shownName: String = place.name) {
    val appName = nav.entry(way)?.label ?: way.pkg
    val pin = wayPin(place, way, appName)
    overlay.show(
        wayPinTitle(shownName, pin.mode, appName),
        listOf(
            pinAction(app, pin),
            MenuAction(if (app.places.hasQuickWay(pin)) "remove from navigation" else "add to navigation") { app.places.toggleQuickWay(pin) },
        ),
    )
}
