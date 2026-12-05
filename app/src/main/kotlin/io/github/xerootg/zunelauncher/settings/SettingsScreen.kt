package io.github.xerootg.zunelauncher.settings

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.core.app.NotificationManagerCompat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.messaging.countWord
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.ZuneAccents
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneScreen

private fun isDefaultHome(context: Context): Boolean =
    Build.VERSION.SDK_INT >= 29 && context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)

@Composable
fun SettingsScreen(app: ZuneApp, requestContacts: () -> Unit, openSources: () -> Unit) {
    val context = LocalContext.current
    val prefs = app.prefs
    val palette = LocalPalette.current
    val contactsGranted by app.contacts.granted.collectAsState()
    val accounts by app.sources.accounts.collectAsState()
    val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
    ZuneScreen("settings") {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            item {
                ZuneRow(
                    "home screen",
                    Modifier.zuneItem(0),
                    detail = if (isDefaultHome(context)) "this is your home screen" else "tap to choose this as your home screen",
                ) {
                    context.startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            item {
                ZuneRow(
                    "theme",
                    Modifier.zuneItem(1),
                    detail = when (prefs.theme) {
                        "dark" -> "dark"
                        "light" -> "light"
                        else -> "follows the system"
                    },
                ) { prefs.cycleTheme() }
            }
            item {
                ZuneRow(
                    "accent",
                    Modifier.zuneItem(2),
                    detail = ZuneAccents[prefs.accent % ZuneAccents.size].first,
                    leading = { Box(Modifier.size(44.dp).background(palette.accent)) },
                ) { prefs.cycleAccent(ZuneAccents.size) }
            }
            item {
                ZuneRow("app icons", Modifier.zuneItem(3), detail = if (prefs.showIcons) "shown in lists" else "hidden") {
                    prefs.toggleIcons()
                }
            }
            item {
                ZuneRow(
                    "now playing controls",
                    Modifier.zuneItem(4),
                    detail = if (prefs.transportAlways) "always shown" else "on touch: tap the cover to show them",
                ) { prefs.toggleTransportAlways() }
            }
            item {
                ZuneRow(
                    "tilt",
                    Modifier.zuneItem(5),
                    detail = when {
                        !prefs.tilt -> "off"
                        app.tilt.animationsRemoved -> "off while animations are removed in system settings"
                        else -> "on"
                    },
                ) { prefs.toggleTilt() }
            }
            item {
                ZuneRow(
                    "contacts access",
                    Modifier.zuneItem(6),
                    detail = if (contactsGranted) "allowed" else "tap to allow",
                    onClick = if (contactsGranted) ({}) else requestContacts,
                )
            }
            item {
                // Read on every recomposition; returning from the system screen recomposes.
                val allowed = NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
                ZuneRow(
                    "notifications",
                    Modifier.zuneItem(7),
                    detail = if (allowed) "shown under each app; tap to change" else "tap to allow, then each app shows its own",
                ) {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            item {
                ZuneRow(
                    "media sources",
                    Modifier.zuneItem(8),
                    detail = when (accounts.size) {
                        0 -> "this phone; tap to add a music server such as navidrome, or a jellyfin server"
                        1 -> "this phone and one server"
                        else -> "this phone and ${countWord(accounts.size)} servers"
                    },
                    onClick = openSources,
                )
            }
            item {
                ZuneRow(
                    "about",
                    Modifier.zuneItem(9),
                    detail = "version $version · GPL v3 · Selawik font under the SIL Open Font License",
                ) {}
            }
        }
    }
}
