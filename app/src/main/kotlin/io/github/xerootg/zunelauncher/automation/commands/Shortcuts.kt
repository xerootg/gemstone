package io.github.xerootg.zunelauncher.automation.commands

import io.github.xerootg.zunelauncher.apps.ShortcutState
import io.github.xerootg.zunelauncher.apps.shortcutBlockedLine
import io.github.xerootg.zunelauncher.apps.shortcutState
import io.github.xerootg.zunelauncher.automation.Fired

/**
 * What the shortcut opener needs of the phone, kept this narrow so the way it reads the answers
 * can be checked without one.
 */
interface ShortcutAccess {
    /** Whether apps' shortcuts can be read and started, which only the home app may. */
    val available: Boolean

    /**
     * Whether the app's shortcut is enabled, null when the app no longer offers it, or a failure
     * when it cannot be read just now (its profile paused or locked).
     */
    fun enabled(appKey: String, shortcutId: String): Result<Boolean?>

    /** Starts it; false when it could not be started. */
    fun start(appKey: String, shortcutId: String): Boolean
}

/**
 * The line for a chosen shortcut that cannot be started, by its [state]; [appName] is the app's
 * name when it was chosen. Null when it can be started.
 */
fun shortcutLine(state: ShortcutState, appName: String): String? =
    if (state == ShortcutState.Gone) "$appName no longer offers this shortcut" else shortcutBlockedLine(state, appName)

/** Starts apps' shortcuts, which can be read and started only while this launcher is the home app. */
class ShortcutOpener(private val shortcuts: ShortcutAccess) : Opener<ShortcutCommand> {
    override fun look(commands: List<ShortcutCommand>): Look {
        if (!shortcuts.available) return Look(all = shortcutBlockedLine(ShortcutState.NotHome, null))
        val each = commands.mapNotNull { command -> shortcutLine(stateOf(command), command.appName)?.let { command.id to it } }
        return Look(each = each.toMap())
    }

    override fun open(command: ShortcutCommand): Fired = when {
        shortcuts.start(command.appKey, command.shortcutId) -> Fired.Done("opened")
        !shortcuts.available -> Fired.Failed(shortcutBlockedLine(ShortcutState.NotHome, null).orEmpty())
        else -> Fired.Failed("the app would not open it just now")
    }

    private fun stateOf(command: ShortcutCommand): ShortcutState {
        val found = shortcuts.enabled(command.appKey, command.shortcutId)
        val enabled = found.getOrNull()
        return shortcutState(home = true, readable = found.isSuccess, offered = enabled != null, enabled = enabled == true)
    }
}
