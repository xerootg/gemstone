package io.github.xerootg.zunelauncher.navigation

import android.content.Context
import android.os.Process
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.data.AppEntry

/**
 * The owner's navigation apps as the launcher should treat them now: the [maps] default, the
 * apps of the owner's own profile ([installed], one entry a package), which of them take a map
 * address ([takesGeo]), the [saved] choice of apps and the [last] default way chosen. [known] is
 * false until the apps list has arrived, so nothing is greyed before it is known to be missing.
 */
class Navigation(
    val maps: Maps?,
    val installed: List<AppEntry>,
    val takesGeo: Set<String>,
    val saved: Set<String>?,
    val last: Way?,
    val known: Boolean,
) {
    /** The default maps app's package, which stands in for the choice until the owner makes one. */
    val standIn: Set<String> = setOfNotNull((maps as? Maps.App)?.entry?.component?.packageName)

    /** The chosen apps that are installed: the default maps app first, then by name. */
    val chosen: List<AppEntry> = (saved ?: standIn).let { pkgs ->
        installed.filter { it.component.packageName in pkgs }.sortedBy { it.component.packageName !in standIn }
    }

    /** Every way the chosen apps offer, app by app. */
    val ways: List<Way> = chosen.flatMap { entry ->
        val pkg = entry.component.packageName
        modesFor(pkg, pkg in takesGeo).map { Way(pkg, it) }
    }

    private val byPkg = installed.associateBy { it.component.packageName }

    fun entry(way: Way): AppEntry? = byPkg[way.pkg]

    fun label(way: Way): String = wayLabel(way.mode, byPkg[way.pkg]?.label ?: way.pkg)

    fun tap(place: Place): PlaceTap = placeTap(place.way, ways, last, saved != null, maps == Maps.Chooser)

    /** Why [place] cannot be reached, once that is known; null while it can, or while unknown. */
    fun blocked(place: Place): String? = if (known) (tap(place) as? PlaceTap.Blocked)?.reason else null

    /** Takes [way] to [place]; a way whose app has gone does nothing. */
    fun go(app: ZuneApp, context: Context, place: Place, way: Way) {
        entry(way)?.let { startWay(app, context, it, way, place) }
    }

    /** What a tap on [place] does: its default way, or the chooser; a blocked place does nothing. */
    fun go(app: ZuneApp, context: Context, place: Place) {
        when (val tap = tap(place)) {
            is PlaceTap.Go -> go(app, context, place, tap.way)
            PlaceTap.Chooser -> showInChooser(context, place)
            is PlaceTap.Blocked -> Unit
        }
    }
}

/**
 * The navigation apps, asked afresh as [rememberMaps] asks for the default maps app. When not
 * [wanted], as on a home list with no place pinned, the system is not asked at all.
 */
@Composable
fun rememberNavigation(app: ZuneApp, wanted: Boolean = true): Navigation {
    val context = LocalContext.current
    val apps by app.apps.apps.collectAsState()
    val saved by app.places.apps.collectAsState()
    val last by app.places.lastWay.collectAsState()
    val maps = rememberMaps(app, wanted)
    val known = mapsKnown(app)
    // Ways are only ever started in the owner's own profile, where the defaults are set.
    val installed = remember(apps) { apps.filter { it.user == Process.myUserHandle() }.distinctBy { it.component.packageName } }
    val takesGeo = remember(apps, wanted) { if (wanted) mapsHandlers(context) else emptySet() }
    return remember(maps, installed, takesGeo, saved, last, known) { Navigation(maps, installed, takesGeo, saved, last, known) }
}
