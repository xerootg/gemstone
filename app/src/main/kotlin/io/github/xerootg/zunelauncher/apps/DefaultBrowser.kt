package io.github.xerootg.zunelauncher.apps

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.util.Log
import io.github.xerootg.zunelauncher.data.AppEntry

/**
 * The browser "internet" opens, by package: the owner's default when it is one of the [handlers]
 * that view a web address and has a screen to launch, else the first such handler in the order
 * the system lists them, else none. [resolved] is what the system resolves a web address to; with
 * no default set, that is the system's own chooser, which is no browser.
 */
fun pickBrowser(resolved: String?, handlers: List<String>, launchable: Set<String>): String? {
    val usable = handlers.filter { it in launchable }
    return resolved?.takeIf { it in usable } ?: usable.firstOrNull()
}

/**
 * The launchable entry of the owner's default browser among [apps], or null when no browser is
 * installed. Asked of the system each time, so a change of default is picked up. Only the
 * owner's own profile is looked at, where the default is set.
 */
fun defaultBrowser(context: Context, apps: List<AppEntry>): AppEntry? {
    val mine = apps.filter { it.user == Process.myUserHandle() }
    val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://")).addCategory(Intent.CATEGORY_BROWSABLE)
    val pm = context.packageManager
    val pkg = try {
        val resolved = pm.resolveActivity(web, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        val handlers = pm.queryIntentActivities(web, PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo.packageName }.distinct()
        pickBrowser(resolved, handlers, mine.mapTo(HashSet()) { it.component.packageName })
    } catch (e: Exception) {
        Log.w("DefaultBrowser", "cannot resolve the browser (${e.javaClass.simpleName})")
        null
    }
    return pkg?.let { p -> mine.firstOrNull { it.component.packageName == p } }
}
