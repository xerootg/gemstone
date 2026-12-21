package io.github.xerootg.gemstone.clock

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.automation.UnreadableList
import io.github.xerootg.gemstone.calendar.TimeSetting
import io.github.xerootg.gemstone.calendar.rememberNow
import io.github.xerootg.gemstone.calendar.rememberTimeSetting
import io.github.xerootg.gemstone.settings.readOnResume
import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.ChoiceGroup
import io.github.xerootg.gemstone.ui.ChoiceOption
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemList
import io.github.xerootg.gemstone.ui.GemPivot
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.GemToolbar
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.MenuAction
import io.github.xerootg.gemstone.ui.PivotState
import io.github.xerootg.gemstone.ui.Question
import io.github.xerootg.gemstone.ui.Status
import io.github.xerootg.gemstone.ui.StripTop
import io.github.xerootg.gemstone.ui.ToolbarAction
import io.github.xerootg.gemstone.ui.gemUnits
import java.time.Instant

/** The twist's names, in [ClockSection]'s order. */
internal val Tabs = listOf("alarms", "timer", "stopwatch")

/** The lengths the timer offers ready made, in millis. */
internal val Lengths = listOf(1, 3, 5, 10, 15, 30, 45, 60).map { it * 60_000L }

/** Said while the saved alarms cannot be read. */
private const val CannotRead = "the saved alarms cannot be read by this launcher"

/**
 * The clock: a twist of "alarms", the owner's alarms with the next one named under the strip,
 * "timer", one timer with lengths ready made, and "stopwatch", which goes on counting while the
 * app is away. A tap on an alarm switches it on or off, and holding one changes or deletes it.
 * What is ringing offers snooze and dismiss from its own section, and while the clock is in
 * front when something starts to ring, its ringing screen comes up over it.
 */
@Composable
internal fun ClockScreen(app: GemApp, pivot: PivotState, open: (ClockPage) -> Unit) {
    val clock = app.clock
    val now = rememberNow()
    val setting = rememberTimeSetting(now)
    val alarms by clock.alarms.collectAsState()
    val timer by clock.timer.collectAsState()
    val waiting by clock.waiting.collectAsState()
    val sleeping by clock.sleeping.collectAsState()
    val today = remember(now, setting.zone) { Instant.ofEpochMilli(now).atZone(setting.zone) }
    val due = remember(alarms, today) { AlarmRules.next(alarms, today) }
    val section = ClockSection.entries[pivot.section.coerceIn(0, Tabs.lastIndex)]
    GemScreen("clock", contentTop = StripTop) {
        GemPivot(
            Tabs,
            caption = ClockLines.caption(section, due, waiting, timer, today, setting.is24, setting.locale, sleeping = sleeping),
            pivot = pivot,
        ) { page ->
            when (ClockSection.entries[page]) {
                ClockSection.Alarms -> AlarmsSection(app, setting, open)
                ClockSection.Timer -> TimerSection(app, open)
                ClockSection.Stopwatch -> StopwatchSection(app)
            }
        }
    }
}

/**
 * The alarms, the next one's time under the strip. What stands in an alarm's way (notices off,
 * no ringing screen over a locked phone, no ringing at the very minute, the alarm volume off)
 * is a row at the top, and goes once it is seen to on a system screen.
 */
@Composable
private fun AlarmsSection(app: GemApp, setting: TimeSetting, open: (ClockPage) -> Unit) {
    val clock = app.clock
    val context = LocalContext.current
    val activity = LocalActivity.current
    val overlay = LocalOverlay.current
    val alarms by clock.alarms.collectAsState()
    val unreadable by clock.store.unreadable.collectAsState()
    val waiting by clock.waiting.collectAsState()
    val sleeping by clock.sleeping.collectAsState()
    // Read again each time the clock comes back, as each is changed on a system screen.
    val notices = readOnResume { ClockNotifications.shown(context) }
    val overLock = readOnResume { canRingOverLock(context) }
    val exact = readOnResume { clock.exact() }
    val volume = readOnResume { alarmVolume(context) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val permission = Manifest.permission.POST_NOTIFICATIONS
        app.prefs.noteAnswer(permission, granted, activity?.shouldShowRequestPermissionRationale(permission) == true)
    }
    GemList {
        item(key = "toolbar") {
            val ring = waiting?.takeIf { it.alarmId != null }
            GemToolbar(
                listOfNotNull(
                    // Snooze while it rings. Dismiss also while it sleeps after a snooze, so that a sleep can be ended.
                    ring?.takeIf { it.sounding }?.let { ToolbarAction(GemIcon.JumpAhead, "snooze for ${AlarmRules.SNOOZE_MINUTES} minutes") { clock.snooze() } },
                    ring?.let { ToolbarAction(GemIcon.Done, "dismiss") { clock.dismiss() } },
                    ToolbarAction(GemIcon.Add, "add an alarm", enabled = !unreadable) { open(ClockPage.AlarmForm(start = clock.draft())) },
                ),
            )
        }
        if (unreadable) {
            item(key = "unreadable") {
                UnreadableList(
                    CannotRead,
                    "add an alarm",
                    reload = { clock.readAlarmsAgain() },
                    startOver = { clock.startAlarmsOver() },
                    lost = "the alarms saved before are lost.",
                )
            }
        }
        if (!notices) {
            item(key = "notices") {
                GemRow(
                    "show alarms on screen",
                    detail = "without the launcher's notices an alarm only sounds: nothing shows to snooze or dismiss it",
                    detailLines = AllLines,
                ) { allowNotices(app, context, activity, ask) }
            }
        }
        if (!overLock) {
            item(key = "lock screen") {
                GemRow(
                    "show alarms over the lock screen",
                    detail = "the ringing screen stays off a locked phone until android allows it",
                    detailLines = AllLines,
                ) { openSystem(context, Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
            }
        }
        if (!exact) {
            item(key = "on time") {
                GemRow(
                    "let alarms ring on time",
                    detail = "android may bring each alarm some minutes late until this is allowed",
                    detailLines = AllLines,
                ) { openSystem(context, Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)) }
            }
        }
        if (volume == 0) {
            item(key = "volume") {
                GemRow("the alarm volume is off", detail = "until it is turned up, an alarm only vibrates", detailLines = AllLines) {
                    openSystem(context, Intent(Settings.ACTION_SOUND_SETTINGS))
                }
            }
        }
        if (alarms.isEmpty() && !unreadable) item(key = "empty") { Status("no alarms yet") }
        items(alarms, key = { it.id }) { alarm ->
            val time = AlarmRules.clock(alarm.minuteOfDay, setting.is24, setting.locale)
            GemRow(
                title = time,
                detail = ClockLines.alarm(alarm, waiting, setting.zone, setting.is24, setting.locale, sleeping = sleeping),
                checked = alarm.on,
                onLongClick = {
                    overlay.show(
                        time,
                        listOf(
                            MenuAction("change") { open(ClockPage.AlarmForm(id = alarm.id)) },
                            MenuAction("delete") { overlay.ask(Question("delete the $time alarm?", "delete it", onConfirm = { clock.remove(alarm.id) })) },
                        ),
                    )
                },
                clickLabel = if (alarm.on) "switch off" else "switch on",
            ) { clock.setOn(alarm.id, !alarm.on) }
        }
    }
}

/** The timer: what is left in large figures, held or started from the toolbar, and ready-made lengths while it is idle. */
@Composable
private fun TimerSection(app: GemApp, open: (ClockPage) -> Unit) {
    val clock = app.clock
    val timer by clock.timer.collectAsState()
    val waiting by clock.waiting.collectAsState()
    val rings = waiting?.alarmId == null && waiting != null
    // Read again each frame while it runs, so it comes to 0:00 on the very second.
    val left = rememberWhile(timer.endsAt != null) { TimerRules.left(timer, System.currentTimeMillis()) }.let { if (rings) 0L else it }
    val state = TimerRules.state(timer, System.currentTimeMillis())
    GemList {
        item(key = "toolbar") {
            GemToolbar(
                when {
                    rings -> listOf(ToolbarAction(GemIcon.Done, "dismiss") { clock.dismiss() })
                    state == TimerState.Held -> listOf(
                        ToolbarAction(GemIcon.Play, "resume") { clock.startTimer() },
                        ToolbarAction(GemIcon.Remove, "cancel") { clock.cancelTimer() },
                    )
                    state == TimerState.Running -> listOf(
                        ToolbarAction(GemIcon.Pause, "hold") { clock.holdTimer() },
                        ToolbarAction(GemIcon.Remove, "cancel") { clock.cancelTimer() },
                    )
                    else -> listOf(ToolbarAction(GemIcon.Play, "start") { clock.startTimer() })
                },
            )
        }
        item(key = "time") {
            BigTime(ClockText.countdown(left), ClockText.length(left))
            if (timer.name.isNotBlank()) GemText(timer.name, GemType.Big.copy(color = LocalPalette.current.dim), Modifier.padding(start = gemUnits(8f)))
        }
        if (state == TimerState.Idle && !rings) {
            item(key = "lengths") {
                ChoiceGroup(
                    Lengths.map { ChoiceOption(it, ClockText.length(it)) },
                    timer.lengthMs.takeIf { it in Lengths },
                    context = "timer length",
                ) { clock.setTimerLength(it, timer.name) }
            }
            item(key = "another") {
                GemRow("another length", detail = "hours and minutes of your own") { open(ClockPage.TimerLength) }
            }
        }
    }
}

/** The stopwatch: its reading in large figures, started, stopped, lapped and reset from the toolbar, and the laps taken, latest first. */
@Composable
private fun StopwatchSection(app: GemApp) {
    val clock = app.clock
    val watch by clock.stopwatch.collectAsState()
    val reading = rememberWhile(watch.running) { clock.reading() }
    val laps = remember(watch) { StopwatchRules.laps(watch) }
    val fresh = !watch.running && reading == 0L && laps.isEmpty()
    GemList {
        item(key = "toolbar") {
            GemToolbar(
                when {
                    fresh -> listOf(ToolbarAction(GemIcon.Play, "start") { clock.startStopwatch() })
                    watch.running -> listOf(
                        ToolbarAction(GemIcon.Flag, "lap") { clock.lapStopwatch() },
                        ToolbarAction(GemIcon.Pause, "stop") { clock.stopStopwatch() },
                    )
                    else -> listOf(
                        ToolbarAction(GemIcon.Play, "start again") { clock.startStopwatch() },
                        ToolbarAction(GemIcon.FromStart, "reset") { clock.resetStopwatch() },
                    )
                },
            )
        }
        item(key = "time") { BigTime(ClockText.stopwatch(reading), ClockText.length(reading)) }
        if (laps.isEmpty() && !fresh) item(key = "no laps") { Status("no laps yet: tap the flag to take one") }
        items(laps, key = { it.number }) { lap -> GemRow("lap ${lap.number}", detail = ClockLines.lap(lap), onClick = {}) }
    }
}

/** Whether a ringing screen may show over a locked phone: before Android 14 always, then while the owner allows full-screen notices. */
internal fun canRingOverLock(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
        context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() == true

/** How loud the alarm's own volume is, as a share of its loudest; zero is off. */
internal fun alarmVolume(context: Context): Int = context.getSystemService(AudioManager::class.java)?.getStreamVolume(AudioManager.STREAM_ALARM) ?: 1

/**
 * Asks for the launcher's notices. Where asking can show nothing (refused for good, or the
 * launcher's notices switched off in system settings, as they can be on any version) the row
 * opens the launcher's notification page there instead.
 */
private fun allowNotices(app: GemApp, context: Context, activity: Activity?, ask: ActivityResultLauncher<String>) {
    val permission = Manifest.permission.POST_NOTIFICATIONS
    val canAsk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED &&
        (!app.prefs.hasRefused(permission) || activity?.shouldShowRequestPermissionRationale(permission) == true)
    if (canAsk) {
        ask.launch(permission)
    } else {
        openSystem(context, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }
}

/** Opens a system screen; a phone without it logs rather than crashing the clock. */
private fun openSystem(context: Context, intent: Intent) {
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Log.w("ClockScreen", "no system screen for ${intent.action}", e)
    }
}
