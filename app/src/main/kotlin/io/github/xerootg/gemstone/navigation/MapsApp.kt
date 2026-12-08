package io.github.xerootg.gemstone.navigation

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Process
import android.util.Log
import androidx.core.net.toUri
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.apps.AppPick
import io.github.xerootg.gemstone.apps.launchApp
import io.github.xerootg.gemstone.apps.pickDefaultApp
import io.github.xerootg.gemstone.data.AppEntry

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
 * The owner's [maps] app, null when no app opens map addresses, and every package that takes a
 * map address ([handlers]), so can be handed a place. Both come from one question to the system.
 */
class MapsApps(val maps: Maps?, val handlers: Set<String>)

/**
 * The owner's maps apps among [apps]. Asked of the system each time, so a change of default is
 * picked up; the system makes no request and reads nothing about where the phone is. Only the
 * owner's own profile is looked at, where the default is set.
 */
fun lookUpMaps(context: Context, apps: List<AppEntry>): MapsApps {
    val mine = apps.filter { it.user == Process.myUserHandle() }
    val probe = viewIntent(MAP_ADDRESS)
    val pm = context.packageManager
    var handlers = emptyList<String>()
    val pick = try {
        val resolved = pm.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        handlers = pm.queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo.packageName }.distinct()
        pickDefaultApp(resolved, handlers, mine.mapTo(HashSet()) { it.component.packageName })
    } catch (e: Exception) {
        Log.w("MapsApp", "cannot resolve the maps app (${e.javaClass.simpleName})")
        AppPick.None
    }
    val maps = when (pick) {
        is AppPick.Use -> mine.firstOrNull { it.component.packageName == pick.pkg }?.let { Maps.App(it) }
        AppPick.Chooser -> Maps.Chooser
        AppPick.None -> null
    }
    return MapsApps(maps, handlers.toSet())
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
 * Starts [way] to [place] in the app [entry]: each of the way's addresses in turn, held to that
 * app, until one opens; when none does, or the way has none, the app itself. The address is all
 * that leaves the launcher, and it is never logged.
 */
fun startWay(app: GemApp, context: Context, entry: AppEntry, way: Way, place: Place) {
    for (intent in wayIntents(way, place)) {
        if (start(context, intent)) return
    }
    launchApp(app, entry)
}

/** What [startWay] asks for, in turn: each of [way]'s addresses for [place], held to the way's app. */
fun wayIntents(way: Way, place: Place): List<Intent> =
    wayAddresses(way, place.name, destinationOf(place.address)).map { viewIntent(it).setPackage(way.pkg) }

/** Hands [place] to the system's chooser as the generic map address, naming no app. */
fun showInChooser(context: Context, place: Place) {
    start(context, viewIntent(geoAddress(place.name, destinationOf(place.address))))
}

private fun start(context: Context, intent: Intent): Boolean = try {
    context.startActivity(intent)
    true
} catch (e: Exception) {
    Log.w("MapsApp", "the maps app did not open (${e.javaClass.simpleName})")
    false
}
