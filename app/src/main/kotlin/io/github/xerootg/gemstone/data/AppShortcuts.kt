package io.github.xerootg.gemstone.data

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.LauncherApps.ShortcutQuery
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** How many shortcut pictures are kept drawn: a few pages of conversations. */
private const val IconsKept = 64

/** An adaptive picture's layers are this wide, of which the middle [AdaptiveShown] is what any mask shows. */
private const val AdaptiveWhole = 108f
private const val AdaptiveShown = 72f

/** How many of an app's shortcuts its menu lists, the ones it ranks first. */
private const val MenuShortcuts = 4

/** What a conversation can be among an app's shortcuts: listed now, pinned here, or kept for a notification. */
private val ConversationFlags = ShortcutQuery.FLAG_MATCH_DYNAMIC or ShortcutQuery.FLAG_MATCH_PINNED or
    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ShortcutQuery.FLAG_MATCH_CACHED else 0)

/**
 * Other apps' shortcuts: the ones an app publishes for jumping straight to something inside it.
 * Android shows them only to the home app, so every call here comes to nothing while this
 * launcher is not the home app ([available] false). An app's shortcuts are read, started and
 * pinned only in that app's own profile.
 */
class AppShortcuts(context: Context) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)
    private val density = context.resources.displayMetrics.densityDpi

    // Shortcuts' pictures by app, profile, id and size; an app changing its shortcuts may change
    // them. Only the latest few are kept, as an app may offer a picture for every conversation.
    private val icons = LruCache<String, ImageBitmap>(IconsKept)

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
                icons.snapshot().keys.filter { it.startsWith("$packageName#") }.forEach(icons::remove)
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
     * The conversations [entry]'s app offers now (see [Conversations]), the most recently changed
     * first: those it lists, those pinned here, and those the system keeps for a conversation's
     * notification. Shortcuts pinned by other launchers are not asked for, as the system gives
     * those only to its own apps.
     */
    fun conversations(entry: AppEntry): List<ShortcutInfo> {
        if (!available) return emptyList()
        val query = ShortcutQuery().setPackage(entry.component.packageName).setQueryFlags(ConversationFlags)
        return read(query, entry.user).filter { it.isEnabled && Conversations.isConversation(it) }.sortedByDescending { it.lastChangedTimestamp }
    }

    /**
     * The conversations any app in this profile offers with the contact [lookup] / [contactId]
     * among its people, matched only by the contact's own address (see [Conversations.isContact]).
     */
    fun conversationsWith(lookup: String, contactId: Long): List<ShortcutInfo> {
        if (!available) return emptyList()
        return read(ShortcutQuery().setQueryFlags(ConversationFlags), Process.myUserHandle()).filter { info ->
            info.isEnabled && Conversations.isConversation(info) &&
                Conversations.personUris(info.extras).any { Conversations.isContact(it, lookup, contactId) }
        }
    }

    /**
     * [info]'s own picture, [px] square, or null when it has none; asked of the system, so off the
     * main thread. One given as an adaptive picture is drawn square too (see [square]).
     */
    fun icon(info: ShortcutInfo, px: Int): ImageBitmap? {
        val key = "${info.`package`}#${userManager.getSerialNumberForUser(info.userHandle)}|${info.id}|$px"
        icons[key]?.let { return it }
        // A change heard while drawing may already have dropped this picture as stale; what was
        // drawn is still shown this once, but not kept for later.
        val seen = _changed.value
        val drawn = try {
            launcherApps.getShortcutIconDrawable(info, density)
                ?.let { if (it is AdaptiveIconDrawable) square(it, px) else it.toBitmap(px, px) }
                ?.asImageBitmap()
        } catch (e: Exception) {
            null
        } ?: return null
        if (_changed.value == seen) icons.put(key, drawn)
        return drawn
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

    /**
     * The ids of every shortcut [entry]'s app has now, in its profile: built in, added as it goes,
     * and pinned here. A failure when they cannot be read: this launcher is not the home app, or
     * the profile is paused or locked, which says nothing about which the app still has.
     */
    fun ids(entry: AppEntry): Result<Set<String>> {
        if (!available) return Result.failure(IllegalStateException("not the home app"))
        val query = ShortcutQuery()
            .setPackage(entry.component.packageName)
            .setQueryFlags(ShortcutQuery.FLAG_MATCH_MANIFEST or ShortcutQuery.FLAG_MATCH_DYNAMIC or ShortcutQuery.FLAG_MATCH_PINNED)
        return try {
            if (userManager.isQuietModeEnabled(entry.user) || !userManager.isUserUnlocked(entry.user)) {
                return Result.failure(IllegalStateException("profile paused or locked"))
            }
            Result.success(launcherApps.getShortcuts(query, entry.user).orEmpty().filter { it.isEnabled }.mapTo(HashSet()) { it.id })
        } catch (e: Exception) {
            Log.w("AppShortcuts", "shortcuts unreadable (${e.javaClass.simpleName})")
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

    // Messaging apps mostly give a person's picture as an adaptive one, which drawn whole goes
    // through the phone's icon mask, a circle on many phones, leaving bare corners. The picture's
    // place is square, so its layers are drawn square instead, cut to the middle part that every
    // mask shows.
    private fun square(picture: AdaptiveIconDrawable, px: Int): Bitmap {
        val whole = (px * AdaptiveWhole / AdaptiveShown).roundToInt()
        val edge = (whole - px) / 2
        return createBitmap(px, px).applyCanvas {
            listOfNotNull(picture.background, picture.foreground).forEach { layer ->
                layer.setBounds(-edge, -edge, whole - edge, whole - edge)
                layer.draw(this)
            }
        }
    }

    private fun packageOf(appKey: String) = appKey.substringBefore('/')

    // The profile the app key names, and none other.
    private fun userOf(appKey: String): UserHandle? =
        appKey.substringAfterLast('#', "").toLongOrNull()?.let { userManager.getUserForSerialNumber(it) }
}
