package io.github.xerootg.zunelauncher.data

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.LauncherApps.ShortcutQuery
import android.content.pm.ShortcutInfo
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** How many of an app's shortcuts its menu lists, the ones it ranks first. */
private const val MenuShortcuts = 4

/**
 * Other apps' shortcuts: the ones an app publishes for jumping straight to something inside it.
 * Android shows them only to the home app, so every call here comes to nothing while this
 * launcher is not the home app ([available] false). An app's shortcuts are read, started and
 * pinned only in that app's own profile.
 */
class AppShortcuts(context: Context) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)

    private val _changed = MutableStateFlow(0)

    /**
     * Goes up whenever any app changes its shortcuts or a profile's apps come or go, so pinned
     * ones are looked up again.
     */
    val changed: StateFlow<Int> = _changed

    init {
        launcherApps.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) = Unit
            override fun onPackageAdded(packageName: String, user: UserHandle) = Unit
            override fun onPackageChanged(packageName: String, user: UserHandle) = Unit
            // Also heard when a work profile is paused or unpaused, which changes what can be read.
            override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) {
                _changed.value++
            }
            override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) {
                _changed.value++
            }
            override fun onShortcutsChanged(packageName: String, shortcuts: MutableList<ShortcutInfo>, user: UserHandle) {
                _changed.value++
            }
        })
    }

    /** Whether this launcher may read other apps' shortcuts, which only the home app may. */
    val available: Boolean
        get() = try {
            launcherApps.hasShortcutHostPermission()
        } catch (e: Exception) {
            // Thrown while the profile is locked; nothing can be read then either.
            false
        }

    /** The shortcuts [entry] offers from its launcher screen, the ones it ranks first. */
    fun of(entry: AppEntry): List<ShortcutInfo> = offered(entry).take(MenuShortcuts)

    /**
     * Every shortcut [entry] offers from its launcher screen now, in its own order: those built
     * into the app first, then the ones it adds as it goes (saved sessions, conversations).
     */
    fun offered(entry: AppEntry): List<ShortcutInfo> {
        if (!available) return emptyList()
        val query = ShortcutQuery()
            .setPackage(entry.component.packageName)
            .setActivity(entry.component)
            .setQueryFlags(ShortcutQuery.FLAG_MATCH_MANIFEST or ShortcutQuery.FLAG_MATCH_DYNAMIC)
        return read(query, entry.user)
            .filter { it.isEnabled }
            // Those built into the app first, then the ones it adds as it goes, each by its rank.
            .sortedWith(compareBy<ShortcutInfo> { !it.isDeclaredInManifest }.thenBy { it.rank })
    }

    /**
     * The shortcut [pin] names as the app has it now, or null when it no longer offers it. A
     * failure when it cannot be read just now: its profile is paused or locked, which says
     * nothing about whether the shortcut is still there.
     */
    fun find(pin: Pin.Shortcut): Result<ShortcutInfo?> {
        // A profile that no longer exists takes its shortcuts with it.
        val user = userOf(pin.appKey) ?: return Result.success(null)
        if (!available) return Result.success(null)
        val query = ShortcutQuery()
            .setPackage(packageOf(pin.appKey))
            .setShortcutIds(listOf(pin.id))
            .setQueryFlags(ShortcutQuery.FLAG_MATCH_MANIFEST or ShortcutQuery.FLAG_MATCH_DYNAMIC or ShortcutQuery.FLAG_MATCH_PINNED)
        // Inside the try as well: a profile removed during the look throws from any of these.
        return try {
            if (userManager.isQuietModeEnabled(user) || !userManager.isUserUnlocked(user)) {
                return Result.failure(IllegalStateException("profile paused or locked"))
            }
            Result.success(launcherApps.getShortcuts(query, user).orEmpty().firstOrNull())
        } catch (e: Exception) {
            Log.w("AppShortcuts", "shortcut unreadable (${e.javaClass.simpleName})")
            Result.failure(e)
        }
    }

    /** Starts the shortcut [id] of the app [appKey]; false when it could not be started. */
    fun start(appKey: String, id: String): Boolean {
        val user = userOf(appKey) ?: return false
        // The system would still start one pinned here after the home role has gone elsewhere,
        // but shortcuts are this launcher's only while it is the home app.
        if (!available) return false
        return try {
            launcherApps.startShortcut(packageOf(appKey), id, null, null, user)
            true
        } catch (e: Exception) {
            Log.w("AppShortcuts", "shortcut would not start (${e.javaClass.simpleName})")
            false
        }
    }

    /**
     * Tells the system which of the app [appKey]'s shortcuts are pinned here, [ids] being all of
     * them, so a pinned one keeps working after the app stops listing it. False when it cannot be
     * told now but may be later: this launcher is not the home app, or the profile is paused or
     * locked. A profile that is gone, or a refusal, is done with: asking again would not help.
     */
    fun keepPinned(appKey: String, ids: List<String>): Boolean {
        val user = userOf(appKey) ?: return true
        if (!available) return false
        // Inside the try as well: a profile removed meanwhile throws from any of these.
        return try {
            if (userManager.isQuietModeEnabled(user) || !userManager.isUserUnlocked(user)) return false
            launcherApps.pinShortcuts(packageOf(appKey), ids, user)
            true
        } catch (e: Exception) {
            Log.w("AppShortcuts", "pinning refused (${e.javaClass.simpleName})")
            true
        }
    }

    private fun read(query: ShortcutQuery, user: UserHandle): List<ShortcutInfo> {
        if (!available) return emptyList()
        return try {
            launcherApps.getShortcuts(query, user).orEmpty()
        } catch (e: Exception) {
            Log.w("AppShortcuts", "shortcuts unavailable (${e.javaClass.simpleName})")
            emptyList()
        }
    }

    private fun packageOf(appKey: String) = appKey.substringBefore('/')

    // The profile the app key names, and none other.
    private fun userOf(appKey: String): UserHandle? =
        appKey.substringAfterLast('#', "").toLongOrNull()?.let { userManager.getUserForSerialNumber(it) }
}
