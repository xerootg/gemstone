package io.github.xerootg.zunelauncher.market

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.net.toUri

/**
 * Whether this launcher may ask the phone's installer to install apps, which the owner switches
 * on for it in system settings, and the way to that switch. Being allowed only lets it ask: the
 * installer still shows the owner every app before it goes on the phone.
 */
internal object InstallPermission {
    fun allowed(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    /** Opens this launcher's own switch; where a phone lacks that screen, the list of every app's switch. */
    fun ask(context: Context) {
        val own = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
        try {
            context.startActivity(own.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
}
