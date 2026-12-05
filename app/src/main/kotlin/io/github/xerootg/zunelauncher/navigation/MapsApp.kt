package io.github.xerootg.zunelauncher.navigation

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Process
import android.util.Log
import androidx.core.net.toUri
import io.github.xerootg.zunelauncher.apps.AppPick
import io.github.xerootg.zunelauncher.apps.pickDefaultApp
import io.github.xerootg.zunelauncher.data.AppEntry

/**
 * An ordinary, complete map address, used only to ask the system which app opens map addresses:
 * a point with a search, as maps apps are asked for every day, so the owner's default answers.
 * Resolving it makes no request and reads nothing about where the phone is.
 */
private const val MAP_ADDRESS = "geo:0,0?q=0,0"

private fun viewIntent(address: String) = Intent(Intent.ACTION_VIEW, address.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/** What "open maps" and the places open: one maps app, or the system's chooser. */
sealed interface Maps {
    data class App(val entry: AppEntry) : Maps

    data object Chooser : Maps
}

/**
 * The owner's maps app among [apps], or null when no app opens map addresses. Asked of the
 * system each time, so a change of default is picked up. Only the owner's own profile is looked
 * at, where the default is set.
 */
fun defaultMaps(context: Context, apps: List<AppEntry>): Maps? {
    val mine = apps.filter { it.user == Process.myUserHandle() }
    val probe = viewIntent(MAP_ADDRESS)
    val pm = context.packageManager
    val pick = try {
        val resolved = pm.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        val handlers = pm.queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo.packageName }.distinct()
        pickDefaultApp(resolved, handlers, mine.mapTo(HashSet()) { it.component.packageName })
    } catch (e: Exception) {
        Log.w("MapsApp", "cannot resolve the maps app (${e.javaClass.simpleName})")
        AppPick.None
    }
    return when (pick) {
        is AppPick.Use -> mine.firstOrNull { it.component.packageName == pick.pkg }?.let { Maps.App(it) }
        AppPick.Chooser -> Maps.Chooser
        AppPick.None -> null
    }
}

/**
 * Opens the system's chooser for a map address, naming no app, so the owner picks one and can set
 * it as the default. Until a default is set, "open maps" lands here: the app picked shows a point
 * rather than its own launch screen. That is the one way through which the chooser offers to keep
 * the pick, and once kept, "open maps" opens that app where it was left.
 */
fun openMapsChooser(context: Context) {
    start(context, viewIntent(MAP_ADDRESS))
}

/**
 * Starts directions to [place] in [maps]. An app that offers an address for turn-by-turn
 * guidance is given that, so guidance starts at once; every other app, and those two if theirs
 * fails, get the generic map address, which any maps app takes. With no default, the generic
 * address goes to the system's chooser. The address is all that leaves the launcher, and it is
 * never logged.
 */
fun startDirections(context: Context, maps: Maps, place: Place) {
    val destination = destinationOf(place.address)
    val generic = viewIntent(geoAddress(place.name, destination))
    if (maps is Maps.App) {
        val pkg = maps.entry.component.packageName
        val guidance = guidanceAddress(pkg, destination)
        if (guidance != null && start(context, viewIntent(guidance).setPackage(pkg))) return
        generic.setPackage(pkg)
    }
    start(context, generic)
}

private fun start(context: Context, intent: Intent): Boolean = try {
    context.startActivity(intent)
    true
} catch (e: Exception) {
    Log.w("MapsApp", "the maps app did not open (${e.javaClass.simpleName})")
    false
}
