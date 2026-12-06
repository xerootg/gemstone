package io.github.xerootg.zunelauncher.automation.commands

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.net.toUri
import io.github.xerootg.zunelauncher.apps.ShortcutState
import io.github.xerootg.zunelauncher.apps.shortcutBlockedLine
import io.github.xerootg.zunelauncher.apps.shortcutState
import io.github.xerootg.zunelauncher.automation.Fired
import io.github.xerootg.zunelauncher.data.AppShortcuts
import io.github.xerootg.zunelauncher.data.Pin
import kotlin.random.Random

/** What starts each kind of command on this phone. */
class Openers(val tasker: Opener<TaskerTask>, val shortcuts: Opener<ShortcutCommand>, val links: Opener<LinkCommand>)

private const val TAG = "Commands"

/** Sends tasks to Tasker, once each, only while it can take them. */
class TaskerOpener(private val context: Context) : Opener<TaskerTask> {
    override fun look(commands: List<TaskerTask>): Look = Look(all = taskerLine(status().first))

    override fun open(command: TaskerTask): Fired {
        val (status, packageName) = status()
        if (packageName == null || status != TaskerStatus.Ready) return Fired.Failed("not sent: ${taskerLine(status)}")
        return try {
            context.sendBroadcast(taskerCall(packageName, command.task, Random.nextLong()).toIntent())
            Fired.Done("sent to tasker")
        } catch (e: Exception) {
            Log.w(TAG, "tasker refused the task (${e.javaClass.simpleName})")
            Fired.Failed("tasker could not be reached")
        }
    }

    // Tasker's state, and the package it is installed as.
    private fun status(): Pair<TaskerStatus, String?> {
        val packages = context.packageManager
        val installed = Tasker.PACKAGES.firstOrNull { isInstalled(packages, it) }
        val permission = context.checkSelfPermission(Tasker.PERMISSION) == PackageManager.PERMISSION_GRANTED
        if (installed == null || !permission) return taskerStatus(installed, permission, null, null, false) to installed
        val receiver = try {
            packages.queryBroadcastReceivers(taskerCheck(installed, Random.nextLong()).toIntent(), 0).isNotEmpty()
        } catch (e: Exception) {
            false
        }
        return taskerStatus(installed, true, pref(Tasker.COLUMN_ENABLED), pref(Tasker.COLUMN_ACCESS), receiver) to installed
    }

    // One way from a call to the broadcast, so the check and the send can never differ.
    private fun TaskerCall.toIntent(): Intent {
        val intent = Intent(action).setPackage(packageName).setData(data.toUri())
        extras.forEach { (key, value) -> intent.putExtra(key, value) }
        return intent
    }

    private fun isInstalled(packages: PackageManager, name: String) = try {
        packages.getPackageInfo(name, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    // One of Tasker's preferences, asked one column at a time; null when it cannot be read.
    private fun pref(column: String): Boolean? = try {
        context.contentResolver.query(Tasker.PREFS.toUri(), arrayOf(column), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) == "true" else null
        }
    } catch (e: Exception) {
        null
    }
}

/**
 * The line for a chosen shortcut that cannot be started, by its [state]; [appName] is the app's
 * name when it was chosen. Null when it can be started.
 */
fun shortcutLine(state: ShortcutState, appName: String): String? =
    if (state == ShortcutState.Gone) "$appName no longer offers this shortcut" else shortcutBlockedLine(state, appName)

/**
 * Starts apps' shortcuts through [shortcuts], which can read and start them only while this
 * launcher is the home app.
 */
class ShortcutOpener(private val shortcuts: AppShortcuts) : Opener<ShortcutCommand> {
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
        val found = shortcuts.find(Pin.Shortcut(command.appKey, command.shortcutId, command.name))
        val info = found.getOrNull()
        return shortcutState(home = true, readable = found.isSuccess, offered = info != null, enabled = info?.isEnabled == true)
    }
}

/** Opens links with the app that handles them. Nothing of an address is ever logged. */
class LinkOpener(private val context: Context) : Opener<LinkCommand> {
    // Which app handles an address is known only by trying: apps are not visible by scheme.
    override fun look(commands: List<LinkCommand>) = Look()

    override fun open(command: LinkCommand): Fired {
        // Checked again, so a link kept before a scheme was refused still never calls or messages.
        linkProblem(command.name, command.address)?.let { return Fired.Failed("not opened: $it") }
        val intent = Intent(Intent.ACTION_VIEW, openedAddress(command.address).toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            Fired.Done("opened")
        } catch (e: ActivityNotFoundException) {
            Fired.Failed(NO_APP)
        } catch (e: Exception) {
            Log.w(TAG, "link would not open (${e.javaClass.simpleName})")
            Fired.Failed("this address could not be opened")
        }
    }

    companion object {
        const val NO_APP = "no app on this phone opens this address"
    }
}
