package io.github.xerootg.gemstone.automation.homeassistant

import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Home Assistant's own app, as the way round when the launcher cannot reach the server: it has
 * ways of its own (its own addresses, its own notifications and widgets) that may still work.
 */
interface HaApp {
    /** Whether it is installed and can be opened. */
    fun installed(): Boolean

    /** Opens it; false when it could not be. */
    fun open(): Boolean

    companion object {
        /** No app at all, where none can be looked for. */
        val None = object : HaApp {
            override fun installed() = false

            override fun open() = false
        }

        /** The app as it is published, its full and its minimal build. */
        val PACKAGES = listOf("io.homeassistant.companion.android", "io.homeassistant.companion.android.minimal")

        /** The line for the entry that opens it while it is not installed. */
        const val NOT_INSTALLED = "the home assistant app is not installed on this phone"
    }
}

/** [HaApp] on this phone: started at its own first screen, as its icon would. */
class PhoneHaApp(private val context: Context) : HaApp {
    private fun launch(): Intent? = HaApp.PACKAGES.firstNotNullOfOrNull { context.packageManager.getLaunchIntentForPackage(it) }

    override fun installed() = launch() != null

    override fun open(): Boolean {
        val intent = launch() ?: return false
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) {
            Log.w("Automation", "home assistant's app would not open (${e.javaClass.simpleName})")
            false
        }
    }
}
