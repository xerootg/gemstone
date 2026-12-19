package io.github.xerootg.gemstone.calendar

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.net.toUri

/**
 * An app the calendar's sections and home's "today" hand over to, such as the to-do source's own
 * app: opened at its own first screen, as its icon would be, the first of [packages] that is
 * installed; without any of them, its web [page] in the browser, when it has one.
 */
class AppHandoff(val name: String, val packages: List<String>, val page: String?) {
    /** What opens it now: the installed app's first screen, else the web page; null when neither is there. */
    fun intent(context: Context): Intent? =
        packages.firstNotNullOfOrNull { context.packageManager.getLaunchIntentForPackage(it) }
            ?: page?.let { Intent(Intent.ACTION_VIEW, it.toUri()) }

    /** Opens it; false when there is nothing to open, or it would not open. */
    fun open(context: Context): Boolean = startHandoff(context, intent(context), name)

    companion object {
        /** Google Keep, behind the calendar's "lists". */
        val Keep = AppHandoff("google keep", listOf("com.google.android.keep"), "https://keep.google.com/")
    }
}

/** The phone's calendar app at its own first screen: the default one, or Android asks which. */
fun calendarAppIntent(): Intent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR)

/** Starts [intent] as a new task; false when there is none or nothing takes it. [name] is only for the log. */
internal fun startHandoff(context: Context, intent: Intent?, name: String): Boolean {
    intent ?: return false
    return try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        Log.w("AppHandoff", "nothing to open $name with")
        false
    } catch (e: SecurityException) {
        Log.w("AppHandoff", "$name would not open (${e.javaClass.simpleName})")
        false
    }
}
