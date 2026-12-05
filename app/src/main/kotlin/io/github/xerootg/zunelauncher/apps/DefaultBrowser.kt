package io.github.xerootg.zunelauncher.apps

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.util.Log
import io.github.xerootg.zunelauncher.data.AppEntry

/**
 * An ordinary web page, used to ask the system which app opens web pages. It is on the domain
 * reserved for documentation, so no installed app claims it as its own link and the owner's
 * default browser is what answers. Resolving it makes no request; the address needs a host,
 * because for a bare scheme the system ignores the default and answers with its own chooser.
 */
private const val WEB_PAGE = "https://www.example.com/"

private fun webIntent() = Intent(Intent.ACTION_VIEW, Uri.parse(WEB_PAGE)).addCategory(Intent.CATEGORY_BROWSABLE)

/** What "internet" opens: a browser's launch screen, or the system's chooser for a web page. */
sealed interface Internet {
    data class Browser(val entry: AppEntry) : Internet

    data object Chooser : Internet
}

/**
 * What "internet" opens among [apps], or null when no browser is installed. Asked of the system
 * each time, so a change of default is picked up. Only the owner's own profile is looked at,
 * where the default is set.
 */
fun defaultBrowser(context: Context, apps: List<AppEntry>): Internet? {
    val mine = apps.filter { it.user == Process.myUserHandle() }
    val web = webIntent()
    val pm = context.packageManager
    val pick = try {
        val resolved = pm.resolveActivity(web, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        val handlers = pm.queryIntentActivities(web, PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo.packageName }.distinct()
        pickDefaultApp(resolved, handlers, mine.mapTo(HashSet()) { it.component.packageName })
    } catch (e: Exception) {
        Log.w("DefaultBrowser", "cannot resolve the browser (${e.javaClass.simpleName})")
        AppPick.None
    }
    return when (pick) {
        is AppPick.Use -> mine.firstOrNull { it.component.packageName == pick.pkg }?.let { Internet.Browser(it) }
        AppPick.Chooser -> Internet.Chooser
        AppPick.None -> null
    }
}

/**
 * Opens the system's chooser for a web page, naming no browser, so the owner picks one and can
 * set it as the default. The chosen browser then opens [WEB_PAGE].
 */
fun openWebChooser(context: Context) {
    try {
        context.startActivity(webIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Log.w("DefaultBrowser", "no app opens web pages")
    }
}
