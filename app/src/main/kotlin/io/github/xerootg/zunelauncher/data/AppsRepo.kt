package io.github.xerootg.zunelauncher.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.net.Uri
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

class AppEntry(val label: String, val component: ComponentName, val user: UserHandle, val key: String) {
    /** Matches the key notifications are grouped under: every activity of a package shares it. */
    val owner: String = component.packageName + key.substring(key.lastIndexOf('#'))
}

/** Every launchable activity across the user's profiles, kept current as packages change. */
class AppsRepo(private val context: Context) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val infos = ConcurrentHashMap<String, LauncherActivityInfo>()
    private val icons = ConcurrentHashMap<String, ImageBitmap>()
    private val sizePx = (48 * context.resources.displayMetrics.density).toInt()

    // Pictures drawn bigger than a list icon, like an inbox row's, get their own sharper copy;
    // only those few apps pay for it, not every app in the list.
    private val largePx = (96 * context.resources.displayMetrics.density).toInt()

    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    val apps: StateFlow<List<AppEntry>> = _apps

    init {
        launcherApps.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) = changed(packageName)
            override fun onPackageAdded(packageName: String, user: UserHandle) = changed(packageName)
            override fun onPackageChanged(packageName: String, user: UserHandle) = changed(packageName)
            override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = refresh()
            override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = refresh()
        })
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
                    if (info.componentName.packageName == context.packageName) continue
                    val key = "${info.componentName.flattenToString()}#$serial"
                    infos[key] = info
                    found += AppEntry(info.label.toString(), info.componentName, user, key)
                }
            }
            found.sortBy { it.label.lowercase() }
            _apps.value = found
            // Warm the icon cache so lists never show icons popping in.
            for (entry in found) icon(entry)
        }
    }

    fun find(key: String): AppEntry? = _apps.value.firstOrNull { it.key == key }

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
