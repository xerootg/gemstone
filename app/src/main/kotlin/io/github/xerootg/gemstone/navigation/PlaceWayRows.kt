package io.github.xerootg.gemstone.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.apps.AppIcon
import io.github.xerootg.gemstone.apps.pinAction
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

/**
 * A place taken one chosen way, on home or the navigation page: the place and the mode ("work ·
 * transit"), the way under it, the place's initial with the app's icon on its corner. A tap goes
 * straight that way. One whose place was removed or whose app is gone stays, greyed, with a line
 * saying why, and a tap then opens its menu of [actions], as a hold always does. A screen reader
 * hears the name and the line as words, and what a tap will do.
 */
@Composable
fun PlaceWayRow(app: GemApp, pin: Pin.PlaceWay, nav: Navigation, actions: List<MenuAction>, modifier: Modifier = Modifier) {
    val overlay = LocalOverlay.current
    val palette = LocalPalette.current
    val context = LocalContext.current
    val places by app.places.places.collectAsState()
    val state = nav.state(pin, places, app.places.unreadable)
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
        clickLabel = if (ready != null) "go" else "show options",
        onClick = { if (ready != null) nav.go(app, context, ready.place, ready.way) else menu() },
    )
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

/** The menu for [place] by [way]: pin it to home, and add it to the navigation page, or undo either. */
fun showWayChoices(app: GemApp, overlay: OverlayState, nav: Navigation, place: Place, way: Way) {
    val appName = nav.entry(way)?.label ?: way.pkg
    val pin = wayPin(place, way, appName)
    overlay.show(
        wayPinTitle(place.name, pin.mode, appName),
        listOf(
            pinAction(app, pin),
            MenuAction(if (app.places.hasQuickWay(pin)) "remove from navigation" else "add to navigation") { app.places.toggleQuickWay(pin) },
        ),
    )
}
