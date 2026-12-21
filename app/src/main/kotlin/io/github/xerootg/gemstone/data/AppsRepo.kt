package io.github.xerootg.gemstone.data

import android.content.ComponentName
import io.github.xerootg.gemstone.MainActivity
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import io.github.xerootg.gemstone.apps.named
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * One launchable activity in one profile. [label] is the name the launcher shows, the owner's
 * own name for it where they gave one; [ownLabel] is the app's.
 */
class AppEntry(val label: String, val component: ComponentName, val user: UserHandle, val key: String, val ownLabel: String = label) {
    /** Matches the key notifications are grouped under: every activity of a package shares it. */
    val owner: String = component.packageName + key.substring(key.lastIndexOf('#'))
}

/**
 * Every launchable activity across the user's profiles, kept current as packages change and
 * named as the owner chose in [names]. [onUninstalled] hears of a package gone from a profile,
 * by package and profile serial, so what was kept about it can be forgotten.
 */
class AppsRepo(private val context: Context, names: StateFlow<Map<String, String>>, private val onUninstalled: (String, Long) -> Unit) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val infos = ConcurrentHashMap<String, LauncherActivityInfo>()
    private val icons = ConcurrentHashMap<String, ImageBitmap>()
    private val sizePx = (48 * context.resources.displayMetrics.density).toInt()

    // Pictures drawn bigger than a list icon, like an inbox row's, get their own sharper copy;
    // only those few apps pay for it, not every app in the list.
    private val largePx = (96 * context.resources.displayMetrics.density).toInt()

    private val installed = MutableStateFlow<List<AppEntry>>(emptyList())

    /** Every app under the name the launcher shows, in that name's order. */
    val apps: StateFlow<List<AppEntry>> = combine(installed, names) { found, chosen ->
        named(found, chosen, AppEntry::key, AppEntry::ownLabel) { entry, name -> AppEntry(name, entry.component, entry.user, entry.key, entry.ownLabel) }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    init {
        launcherApps.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) {
                // Updates do not come here, but check the package is really gone before forgetting.
                if (!isInstalled(packageName, user)) onUninstalled(packageName, userManager.getSerialNumberForUser(user))
                changed(packageName)
            }
            override fun onPackageAdded(packageName: String, user: UserHandle) = changed(packageName)
            override fun onPackageChanged(packageName: String, user: UserHandle) = changed(packageName)
            override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = refresh()
            override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = refresh()
        })
    }

    private fun isInstalled(packageName: String, user: UserHandle): Boolean = try {
        launcherApps.getApplicationInfo(packageName, 0, user) != null
    } catch (e: Exception) {
        false
    }

    private fun changed(packageName: String) {
        icons.keys.removeAll { it.startsWith("$packageName/") }
        refresh()
    }

    fun refresh() {
        scope.launch {
            val found = ArrayList<AppEntry>()
            for (user in userManager.userProfiles) {
                val serial = userManager.getSerialNumberForUser(user)
                val activities = try {
                    launcherApps.getActivityList(null, user)
                } catch (e: Exception) {
                    Log.w("AppsRepo", "profile $serial unavailable", e)
                    continue
                }
                for (info in activities) {
                    // The launcher does not list itself, but does list its own apps (the calculator).
                    if (info.componentName == ComponentName(context, MainActivity::class.java)) continue
                    val key = "${info.componentName.flattenToString()}#$serial"
                    infos[key] = info
                    found += AppEntry(info.label.toString(), info.componentName, user, key)
                }
            }
            installed.value = found
            // Warm the icon cache so lists never show icons popping in.
            for (entry in found) icon(entry)
        }
    }

    /**
     * The phone's settings app, which is never hidden: every app that opens the phone's
     * settings, since where more than one does, asking for the default one names the chooser.
     * Asked afresh each time, off the main thread, as an app can add a settings screen later.
     */
    fun settingsPackages(): Set<String> =
        try {
            context.packageManager.queryIntentActivities(Intent(Settings.ACTION_SETTINGS), PackageManager.MATCH_DEFAULT_ONLY)
                .mapTo(HashSet()) { it.activityInfo.packageName }
        } catch (e: Exception) {
            emptySet()
        }

    fun find(key: String): AppEntry? = apps.value.firstOrNull { it.key == key }

    fun cachedIcon(key: String, large: Boolean = false): ImageBitmap? = icons[iconKey(key, large)]

    // Starts with the entry's key, so a package change clears both sizes.
    private fun iconKey(key: String, large: Boolean) = if (large) "$key@large" else key

    suspend fun icon(entry: AppEntry, large: Boolean = false): ImageBitmap? {
        val key = iconKey(entry.key, large)
        icons[key]?.let { return it }
        val info = infos[entry.key] ?: return null
        val px = if (large) largePx else sizePx
        return withContext(Dispatchers.IO) {
            try {
                info.getBadgedIcon(0).toBitmap(px, px).asImageBitmap().also { icons[key] = it }
            } catch (e: Exception) {
                Log.w("AppsRepo", "icon failed for ${entry.key}", e)
                null
            }
        }
    }

    fun launch(entry: AppEntry): Boolean = try {
        launcherApps.startMainActivity(entry.component, entry.user, null, null)
        true
    } catch (e: Exception) {
        Log.w("AppsRepo", "launch failed for ${entry.key}", e)
        false
    }

    fun openInfo(entry: AppEntry) {
        try {
            launcherApps.startAppDetailsActivity(entry.component, entry.user, null, null)
        } catch (e: Exception) {
            Log.w("AppsRepo", "app info failed for ${entry.key}", e)
        }
    }

    fun uninstall(entry: AppEntry) {
        val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:${entry.component.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (entry.user != Process.myUserHandle()) intent.putExtra(Intent.EXTRA_USER, entry.user)
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.w("AppsRepo", "uninstall failed for ${entry.key}", e)
        }
    }
}
