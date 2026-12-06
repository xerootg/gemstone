package io.github.xerootg.zunelauncher.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.apps.AppIcon
import io.github.xerootg.zunelauncher.data.AppEntry
import io.github.xerootg.zunelauncher.motion.LocalBack
import io.github.xerootg.zunelauncher.ui.LetteredList
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.RowPictureLarge
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ZuneText
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.hangFrom
import io.github.xerootg.zunelauncher.ui.lettered
import io.github.xerootg.zunelauncher.ui.zuneUnits

/**
 * The apps that take a map address, and any other the owner has added, each switched on or off
 * as a navigation app. Until the owner first changes one, the default maps app is the one on.
 */
@Composable
fun NavigationAppsScreen(app: ZuneApp, open: (Screen) -> Unit) {
    val nav = rememberNavigation(app)
    val palette = LocalPalette.current
    val on = nav.chosen.mapTo(HashSet()) { it.component.packageName }
    ZuneScreen("navigation apps") {
        ZuneText(
            when {
                nav.saved != null -> "the places offer every way the apps switched on can take them there"
                nav.standIn.isEmpty() -> "the places offer every way the apps switched on can take them there. switch one on to choose"
                else -> "the places offer every way the apps switched on can take them there. your default maps app is on until you change one"
            },
            ZuneType.Detail,
            Modifier.padding(horizontal = zuneUnits(8f)).hangFrom(8f, ZuneType.Detail).padding(bottom = zuneUnits(8f)),
            color = palette.dim,
            maxLines = 4,
        )
        ZuneRow("add an app", detail = "for an app that cannot be handed a place, which opens as it is", detailLines = 2) {
            open(Screen.NavigationAppAdd)
        }
        // An added app that is switched off again leaves the list; it can be added once more.
        val shown = nav.installed.filter { it.component.packageName in nav.takesGeo || it.component.packageName in on }
        val list = remember(shown) { lettered(shown, AppEntry::label) { it.component.packageName } }
        LetteredList(list, Modifier.weight(1f)) { entry, slot ->
            val pkg = entry.component.packageName
            val chosen = pkg in on
            ZuneRow(
                title = entry.label,
                modifier = slot,
                detail = appLine(chosen, pkg in nav.standIn, modesFor(pkg, pkg in nav.takesGeo)),
                titleColor = if (chosen) palette.accent else Color.Unspecified,
                leading = if (app.prefs.showIcons) ({ AppIcon(app.apps, entry, zuneUnits(RowPictureLarge)) }) else null,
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
fun NavigationAppAddScreen(app: ZuneApp) {
    val nav = rememberNavigation(app)
    val self = LocalContext.current.packageName
    val back = LocalBack.current
    val palette = LocalPalette.current
    val on = nav.chosen.mapTo(HashSet()) { it.component.packageName }
    ZuneScreen("add an app") {
        ZuneText(
            "the app opens as it is when you go to a place with it",
            ZuneType.Detail,
            Modifier.padding(horizontal = zuneUnits(8f)).hangFrom(8f, ZuneType.Detail).padding(bottom = zuneUnits(8f)),
            color = palette.dim,
            maxLines = 4,
        )
        val rest = nav.installed.filter { it.component.packageName.let { pkg -> pkg != self && pkg !in nav.takesGeo && pkg !in on } }
        val list = remember(rest) { lettered(rest, AppEntry::label) { it.component.packageName } }
        LetteredList(list, Modifier.weight(1f)) { entry, slot ->
            ZuneRow(
                title = entry.label,
                modifier = slot,
                leading = if (app.prefs.showIcons) ({ AppIcon(app.apps, entry, zuneUnits(RowPictureLarge)) }) else null,
                pictureRow = true,
                onClick = {
                    app.places.chooseApp(entry.component.packageName, true, nav.standIn)
                    back()
                },
            )
        }
    }
}
