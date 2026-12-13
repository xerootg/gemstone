package io.github.xerootg.gemstone.settings

import android.app.role.RoleManager
import android.bluetooth.BluetoothManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect

/**
 * The settings that a system screen or a permission decides, so there is nothing to pick here:
 * one tap on the row goes straight to that screen or question, and the row's line says how
 * things stand now, [onLine] when this launcher has it and [offLine] when not. [systemScreen] is
 * the screen a tap opens; contacts has none, as a tap asks for the permission instead.
 */
enum class SystemSetting(val title: String, val onLine: String, val offLine: String, val systemScreen: String?) {
    HomeScreen(
        "home screen",
        "this launcher is your home screen.",
        "another app is your home screen.",
        Settings.ACTION_HOME_SETTINGS,
    ),
    Contacts(
        "contacts access",
        "contacts lists the people on this phone.",
        "contacts needs access to list the people on this phone.",
        null,
    ),
    Notifications(
        "notifications",
        "each app's row shows its newest notification.",
        "with access, each app's row shows its newest notification.",
        Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS,
    ),
    Bluetooth(
        "bluetooth",
        "bluetooth is on. open system bluetooth settings.",
        "bluetooth is off. open system bluetooth settings.",
        Settings.ACTION_BLUETOOTH_SETTINGS,
    ),
    Wifi(
        "wi-fi",
        "wi-fi is on. open system wi-fi settings.",
        "wi-fi is off. open system wi-fi settings.",
        Settings.ACTION_WIFI_SETTINGS,
    ),
    Sound(
        "sound",
        "volume, vibration and do not disturb in system settings.",
        "open system sound settings.",
        Settings.ACTION_SOUND_SETTINGS,
    ),
    Display(
        "display",
        "brightness, screen timeout and refresh rate in system settings.",
        "open system display settings.",
        Settings.ACTION_DISPLAY_SETTINGS,
    ),
    ;

    fun line(on: Boolean) = if (on) onLine else offLine
}

/** What a tap on contacts access does: ask the system's question, or open this app's page in system settings. */
enum class ContactsTap { Ask, AppSettings }

/**
 * Refused before and the system no longer shows its question ([rationale] false), the refusal is
 * for good and asking again would do nothing, so the switch on this app's page is the way.
 * Once allowed, that page is also where access is taken back.
 */
fun contactsTap(granted: Boolean, refused: Boolean, rationale: Boolean): ContactsTap =
    if (granted || (refused && !rationale)) ContactsTap.AppSettings else ContactsTap.Ask

/** How one of several permissions a feature needs stands just before a tap asks for them. */
data class PermissionStanding(val granted: Boolean, val refused: Boolean, val rationale: Boolean)

/**
 * What a tap does for a feature that needs several permissions together. If any one still
 * missing is refused for good, asking would never bring it back, so the feature cannot work
 * until the switch on this app's page is turned on: that page. Otherwise the system's question,
 * which shows for each one still missing.
 */
fun permissionsTap(standings: Collection<PermissionStanding>): ContactsTap =
    if (standings.any { !it.granted && it.refused && !it.rationale }) ContactsTap.AppSettings else ContactsTap.Ask

/**
 * Each requested permission's answer from a multiple-permission question. One left out of the
 * answers (the question called off) keeps how it stood before ([grantedNow]), so a permission
 * already allowed is not counted as refused.
 */
fun answersFor(permissions: List<String>, answers: Map<String, Boolean>, grantedNow: (String) -> Boolean): Map<String, Boolean> =
    permissions.associateWith { answers[it] ?: grantedNow(it) }

/**
 * Whether the answer to a permission question counts as a refusal, read just after it. A real
 * refusal has the system offer its reasons ([rationale] true). A question dismissed without an
 * answer leaves no reasons, which is the same silence as a refusal the system gives without
 * showing anything; so the first such answer is not counted and the next tap asks again, but
 * one coming back unanswered after an earlier ask ([askedBefore]) is, and the tap after it opens
 * system settings rather than a question that may never show.
 */
fun refusedOnce(granted: Boolean, rationale: Boolean, askedBefore: Boolean): Boolean = !granted && (rationale || askedBefore)

/** Whether this launcher is the home app: the home role from Android 10, before it whichever app answers home. */
internal fun isDefaultHome(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= 29) {
        context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
    } else {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        context.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == context.packageName
    }

/** Whether this launcher may read notifications, which the notification access screen decides. */
internal fun hasNotificationAccess(context: Context): Boolean =
    NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

/** Whether the Bluetooth radio is currently turned on. */
internal fun isBluetoothOn(context: Context): Boolean = try {
    context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true
} catch (_: SecurityException) {
    false
}

/** Whether Wi-Fi is currently turned on. */
internal fun isWifiOn(context: Context): Boolean = try {
    context.applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled == true
} catch (_: SecurityException) {
    false
}

/**
 * [read] now and again each time the launcher comes back to the front, for facts that a
 * system screen opened from here can change while the launcher is away.
 */
@Composable
internal fun <T> readOnResume(read: () -> T): T {
    var value by remember { mutableStateOf(read()) }
    LifecycleResumeEffect(Unit) {
        value = read()
        onPauseOrDispose {}
    }
    return value
}

/** Opens the system screen [action]; a phone without it logs rather than crashing the launcher. */
internal fun Context.openSystem(action: String) {
    try {
        startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Log.w("SystemSettings", "no system screen for $action", e)
    }
}
