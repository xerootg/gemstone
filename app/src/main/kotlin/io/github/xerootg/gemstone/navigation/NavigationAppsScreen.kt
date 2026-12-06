package io.github.xerootg.gemstone.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.apps.AppIcon
import io.github.xerootg.gemstone.data.AppEntry
import io.github.xerootg.gemstone.motion.LocalBack
import io.github.xerootg.gemstone.ui.LetteredList
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.RowPictureLarge
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.hangFrom
import io.github.xerootg.gemstone.ui.lettered
import io.github.xerootg.gemstone.ui.gemUnits

/**
 * The apps that take a map address, and any other the owner has added, each switched on or off
 * as a navigation app. Until the owner first changes one, the default maps app is the one on.
 */
@Composable
fun NavigationAppsScreen(app: GemApp, open: (Screen) -> Unit) {
    val nav = rememberNavigation(app)
    val palette = LocalPalette.current
    val on = nav.chosen.mapTo(HashSet()) { it.component.packageName }
    GemScreen("navigation apps") {
        GemText(
            when {
                nav.saved != null -> "the places offer every way the apps switched on can take them there"
                nav.standIn.isEmpty() -> "the places offer every way the apps switched on can take them there. switch one on to choose"
                else -> "the places offer every way the apps switched on can take them there. your default maps app is on until you change one"
            },
            GemType.Detail,
            Modifier.padding(horizontal = gemUnits(8f)).hangFrom(8f, GemType.Detail).padding(bottom = gemUnits(8f)),
            color = palette.dim,
            maxLines = 4,
        )
        GemRow("add an app", detail = "for an app that cannot be handed a place, which opens as it is", detailLines = 2) {
            open(Screen.NavigationAppAdd)
        }
        // An added app that is switched off again leaves the list; it can be added once more.
        val shown = nav.installed.filter { it.component.packageName in nav.takesGeo || it.component.packageName in on }
        val list = remember(shown) { lettered(shown, AppEntry::label) { it.component.packageName } }
        LetteredList(list, Modifier.weight(1f)) { entry, slot ->
            val pkg = entry.component.packageName
            val chosen = pkg in on
            GemRow(
                title = entry.label,
                modifier = slot,
                detail = appLine(chosen, pkg in nav.standIn, modesFor(pkg, pkg in nav.takesGeo)),
                titleColor = if (chosen) palette.accent else Color.Unspecified,
                leading = if (app.prefs.showIcons) ({ AppIcon(app.apps, entry, gemUnits(RowPictureLarge)) }) else null,
                pictureRow = true,
                onClick = { app.places.chooseApp(pkg, !chosen, nav.standIn) },
            )
        }
    }
}

/**
 * An app's line in the picker: whether it is on, whether it is the default, and what it can do,
 * as bare modes, since the app's name is the row's title.
 */
private fun appLine(on: Boolean, default: Boolean, modes: List<Mode>): String =
    (if (on) "on" else "off") + (if (default) " · default maps app" else "") + " · " + modes.joinToString(", ") { it.key }

/**
 * Every app of the owner's own profile not yet on the picker; a tap adds it, switched on. The
 * launcher itself is left out: going to a place with it would open it over itself.
 */
@Composable
fun NavigationAppAddScreen(app: GemApp) {
    val nav = rememberNavigation(app)
    val self = LocalContext.current.packageName
    val back = LocalBack.current
    val palette = LocalPalette.current
    val on = nav.chosen.mapTo(HashSet()) { it.component.packageName }
    GemScreen("add an app") {
        GemText(
            "the app opens as it is when you go to a place with it",
            GemType.Detail,
            Modifier.padding(horizontal = gemUnits(8f)).hangFrom(8f, GemType.Detail).padding(bottom = gemUnits(8f)),
            color = palette.dim,
            maxLines = 4,
        )
        val rest = nav.installed.filter { it.component.packageName.let { pkg -> pkg != self && pkg !in nav.takesGeo && pkg !in on } }
        val list = remember(rest) { lettered(rest, AppEntry::label) { it.component.packageName } }
        LetteredList(list, Modifier.weight(1f)) { entry, slot ->
            GemRow(
                title = entry.label,
                modifier = slot,
                leading = if (app.prefs.showIcons) ({ AppIcon(app.apps, entry, gemUnits(RowPictureLarge)) }) else null,
                pictureRow = true,
                onClick = {
                    app.places.chooseApp(entry.component.packageName, true, nav.standIn)
                    back()
                },
            )
        }
    }
}
