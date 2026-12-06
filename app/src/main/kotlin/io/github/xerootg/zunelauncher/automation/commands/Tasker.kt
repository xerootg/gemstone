package io.github.xerootg.zunelauncher.automation.commands

/**
 * How Tasker takes a task from another app: a broadcast naming the task, which Tasker accepts
 * only from an app holding its run-tasks permission (one the owner grants, as Android asks), and
 * only while Tasker is switched on with its "allow external access" preference set. Tasker's own
 * preferences say whether those two are set, through its content provider.
 */
object Tasker {
    /** Tasker's Play Store package, then the one sold directly, in the order they are looked for. */
    val PACKAGES = listOf("net.dinglisch.android.taskerm", "net.dinglisch.android.tasker")

    const val PERMISSION = "net.dinglisch.android.tasker.PERMISSION_RUN_TASKS"
    const val ACTION_TASK = "net.dinglisch.android.tasker.ACTION_TASK"
    const val EXTRA_TASK = "task_name"
    const val EXTRA_VERSION = "version_number"
    const val VERSION = "1.1"

    /** Tasker's preferences, with whether it is on and whether other apps may run its tasks. */
    const val PREFS = "content://net.dinglisch.android.tasker/prefs"
    const val COLUMN_ENABLED = "enabled"
    const val COLUMN_ACCESS = "ext_access"

    /** Opens Tasker's preferences on the tab with external access. */
    const val ACTION_OPEN_PREFS = "net.dinglisch.android.tasker.ACTION_OPEN_PREFS"
    const val EXTRA_PREFS_TAB = "tno"
    const val MISC_TAB = 3
}

/** Whether a task can be sent to Tasker now, and if not, what is missing first. */
enum class TaskerStatus { NotInstalled, NoPermission, Off, NoAccess, NoReceiver, Ready }

/**
 * Tasker's state from what the phone says: the [installed] package, if any; whether this launcher
 * holds the run-tasks [permission]; whether Tasker is [enabled] and allows external [access] (null
 * when its preferences could not be read, which counts as not set); and whether its [receiver]
 * for tasks is there. Checked in that order, so the line names the first thing to switch on.
 */
fun taskerStatus(installed: String?, permission: Boolean, enabled: Boolean?, access: Boolean?, receiver: Boolean): TaskerStatus = when {
    installed == null -> TaskerStatus.NotInstalled
    !permission -> TaskerStatus.NoPermission
    enabled != true -> TaskerStatus.Off
    access != true -> TaskerStatus.NoAccess
    !receiver -> TaskerStatus.NoReceiver
    else -> TaskerStatus.Ready
}

/** The line for a Tasker that cannot take a task now, saying exactly what to switch on; null when it can. */
fun taskerLine(status: TaskerStatus): String? = when (status) {
    TaskerStatus.NotInstalled -> "tasker is not installed on this phone"
    TaskerStatus.NoPermission -> "allow this launcher to run tasker tasks: settings, automation, tasker"
    TaskerStatus.Off -> "tasker is switched off: switch it on in tasker"
    TaskerStatus.NoAccess -> "in tasker, switch on preferences, misc, allow external access"
    TaskerStatus.NoReceiver -> "tasker is not taking tasks from other apps: open tasker once"
    TaskerStatus.Ready -> null
}

/**
 * One broadcast to Tasker, as plain values so it can be checked without a phone: sent to
 * [packageName] only, with [action], the [data] that makes each one distinct, and [extras].
 */
data class TaskerCall(val packageName: String, val action: String, val data: String, val extras: Map<String, String>)

/**
 * The broadcast that runs [task] in the Tasker at [packageName]: the name exactly as given, odd
 * characters and all, since Tasker matches it as written. [nonce] makes the data distinct, so
 * two calls are never taken for one.
 */
fun taskerCall(packageName: String, task: String, nonce: Long): TaskerCall = TaskerCall(
    packageName,
    Tasker.ACTION_TASK,
    "id:$nonce",
    mapOf(Tasker.EXTRA_VERSION to Tasker.VERSION, Tasker.EXTRA_TASK to task),
)

/**
 * The broadcast that asks whether the Tasker at [packageName] takes tasks: the same as a real
 * one but naming no task, and never sent. Tasker's receiver only matches a broadcast carrying
 * its kind of data, so the check must carry it too or it would never find the receiver.
 */
fun taskerCheck(packageName: String, nonce: Long): TaskerCall = taskerCall(packageName, "", nonce)
