package io.github.xerootg.gemstone.clock

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.motion.LocalFinish
import io.github.xerootg.gemstone.ui.ChoiceGroup
import io.github.xerootg.gemstone.ui.ChoiceOption
import io.github.xerootg.gemstone.ui.EntryKind
import io.github.xerootg.gemstone.ui.Explain
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemList
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.GemTextBox
import io.github.xerootg.gemstone.ui.GemWideButton
import io.github.xerootg.gemstone.ui.Heading
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.Question
import io.github.xerootg.gemstone.ui.SettingRow
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.onOffLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * A new alarm starting from [start], or the alarm [id] changed: its time typed as an hour and a
 * minute (and am or pm on a 12-hour clock), the days it repeats on (a ready-made set, or the days
 * one by one under "certain days"), a name, its sound, and whether it vibrates. What is typed lives on the page until it is
 * saved; back leaves it unsaved. An alarm already on the list can be deleted here, once that is
 * confirmed. The header is the time as typed, so the page is named by what it makes.
 */
@Composable
internal fun AlarmFormScreen(app: GemApp, id: String?, start: Alarm?) {
    val clock = app.clock
    val context = LocalContext.current
    val finish = LocalFinish.current
    val overlay = LocalOverlay.current
    val locale = LocalConfiguration.current.locales[0]
    val is24 = remember { DateFormat.is24HourFormat(context) }
    val saved = remember(id) { clock.alarm(id) }
    val alarm = remember(id, start) { saved ?: start ?: clock.draft() }
    val (twelve, afternoon) = AlarmRules.twelveHour(alarm.minuteOfDay)
    var hour by remember(alarm) { mutableStateOf((if (is24) alarm.hour else twelve).toString()) }
    var minute by remember(alarm) { mutableStateOf(two(alarm.minute)) }
    var pm by remember(alarm) { mutableStateOf(afternoon) }
    var days by remember(alarm) { mutableStateOf(alarm.days) }
    // Whether the days are being picked one by one: so for any set that is none of the ready-made
    // ones, and from the moment "certain days" is chosen, whatever the days are then.
    var ownDays by remember(alarm) { mutableStateOf(AlarmRules.preset(alarm.days) == null) }
    var name by remember(alarm) { mutableStateOf(alarm.name) }
    var sound by remember(alarm) { mutableStateOf(alarm.sound) }
    var vibrate by remember(alarm) { mutableStateOf(alarm.vibrate) }
    var trouble by remember { mutableStateOf<String?>(null) }
    val time = AlarmRules.typed(hour, minute, pm, is24)
    val problem = when {
        time != null -> null
        is24 -> "type an hour from 0 to 23 and a minute from 0 to 59"
        else -> "type an hour from 1 to 12 and a minute from 0 to 59"
    }

    // The sound's own name, where the owner chose one: read off the main thread, as it may come from another app.
    val chosen = sound?.takeIf { it != SILENT }
    val chosenName by produceState<String?>(null, chosen) {
        val uri = chosen ?: return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching { RingtoneManager.getRingtone(context, uri.toUri())?.getTitle(context) }.getOrNull()
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.let(::picked)
        // The system's picker says silent with no address, and "default" as the phone's own alarm sound.
        sound = when {
            result.resultCode != Activity.RESULT_OK -> sound
            uri == null -> SILENT
            uri == phoneSound(context) -> null
            else -> uri.toString()
        }
    }

    GemScreen(time?.let { AlarmRules.clock(it, is24, locale) } ?: saved?.let { AlarmRules.clock(it.minuteOfDay, is24, locale) } ?: "new alarm") {
        GemList(form = true) {
            item(key = "hour") { GemTextBox(hour, { hour = it.filter(Char::isDigit).take(2) }, "hour", kind = EntryKind.Number) }
            item(key = "minute") { GemTextBox(minute, { minute = it.filter(Char::isDigit).take(2) }, "minute", kind = EntryKind.Number) }
            if (!is24) {
                item(key = "half") {
                    ChoiceGroup(listOf(ChoiceOption(false, "am"), ChoiceOption(true, "pm")), pm, context = "half of the day") { pm = it }
                }
            }
            item(key = "days") { Heading("days") }
            item(key = "sets") {
                // The ready-made sets, then "certain days", the owner's own choice among the days one by one.
                ChoiceGroup(
                    AlarmRules.Days.entries.map { ChoiceOption(it.ordinal, it.word) } + ChoiceOption(AlarmRules.OWN_DAYS, "certain days"),
                    AlarmRules.chosenSet(days, ownDays),
                    context = "days",
                ) { chosen ->
                    // The owner's own choice starts from the days as they stand, to be changed from there.
                    if (chosen == AlarmRules.OWN_DAYS) {
                        ownDays = true
                    } else {
                        ownDays = false
                        days = AlarmRules.Days.entries[chosen].days
                    }
                }
            }
            // The days one by one show only for that choice, so the rest of the form stays near.
            if (ownDays) {
                items(AlarmRules.week(locale), key = { it }) { day ->
                    val on = day in days
                    SettingRow(AlarmRules.dayName(day, locale), checked = on, detail = onOffLine(on)) { days = if (on) days - day else days + day }
                }
            }
            item(key = "name") { GemTextBox(name, { name = it.take(60) }, "name", kind = EntryKind.Label) }
            item(key = "sound") { Heading("sound") }
            item(key = "sounds") {
                ChoiceGroup(
                    listOfNotNull(
                        ChoiceOption(Phone, "the phone's alarm sound"),
                        ChoiceOption(SILENT, "silent"),
                        chosen?.let { ChoiceOption(it, chosenName ?: "the sound chosen") },
                    ),
                    sound ?: Phone,
                    context = "sound",
                ) { sound = it.takeUnless { picked -> picked == Phone } }
                GemRow("choose a sound", detail = "from the phone's own alarm sounds", clickLabel = "choose") {
                    trouble = null
                    // The sound chosen now, or the phone's, stands selected in the picker.
                    val current = chosen?.toUri() ?: phoneSound(context)
                    if (!chooseSound(context, current) { picker.launch(it) }) trouble = NoSoundPicker
                }
            }
            item(key = "trouble") { Explain(trouble.orEmpty(), form = true) }
            item(key = "vibrate") {
                SettingRow("vibrate", checked = vibrate, detail = onOffLine(vibrate)) { vibrate = !vibrate }
            }
            // Always present, so the button does not jump as the time is typed.
            item(key = "problem") { Explain(problem.orEmpty(), form = true) }
            item(key = "save") {
                Spacer(Modifier.height(gemUnits(8f)))
                GemWideButton(GemIcon.Done, "save", enabled = time != null) {
                    val at = time ?: return@GemWideButton
                    clock.save(Alarm(alarm.id, at, days, on = saved?.on ?: true, name = name.trim(), sound = sound, vibrate = vibrate, asked = saved?.asked ?: false))
                    finish()
                }
            }
            if (saved != null) {
                item(key = "delete") {
                    Spacer(Modifier.height(gemUnits(8f)))
                    GemWideButton(GemIcon.Remove, "delete this alarm") {
                        val title = AlarmRules.clock(saved.minuteOfDay, is24, locale)
                        overlay.ask(Question("delete the $title alarm?", "delete it", onConfirm = { clock.remove(saved.id); finish() }))
                    }
                }
            }
        }
    }
}

/** The timer's length typed as hours and minutes, for one the ready-made lengths leave out. It replaces the timer as it stands. */
@Composable
internal fun TimerLengthScreen(app: GemApp) {
    val clock = app.clock
    val finish = LocalFinish.current
    val (hours, minutes) = TimerRules.split(clock.timer.value.lengthMs)
    var hour by remember { mutableStateOf(hours.toString()) }
    var minute by remember { mutableStateOf(two(minutes)) }
    val length = TimerRules.typed(hour, minute)
    GemScreen("timer length") {
        GemList(form = true) {
            item(key = "about") { Explain("how long the timer runs before it rings; this replaces the timer as it stands", form = true) }
            item(key = "hour") { GemTextBox(hour, { hour = it.filter(Char::isDigit).take(2) }, "hours", kind = EntryKind.Number) }
            item(key = "minute") { GemTextBox(minute, { minute = it.filter(Char::isDigit).take(2) }, "minutes", kind = EntryKind.Number) }
            item(key = "problem") {
                Explain(length?.let { "it runs for ${ClockText.length(it)}" } ?: "type a length up to 24 hours", form = true)
            }
            item(key = "save") {
                Spacer(Modifier.height(gemUnits(8f)))
                GemWideButton(GemIcon.Done, "save", enabled = length != null) {
                    clock.setTimerLength(length ?: return@GemWideButton)
                    finish()
                }
            }
        }
    }
}

private fun two(n: Int): String = String.format(Locale.ROOT, "%02d", n)

/** The phone's own alarm sound. */
private fun phoneSound(context: Context): Uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: Settings.System.DEFAULT_ALARM_ALERT_URI

/** Stands in the form for the phone's own alarm sound, which the alarm keeps as none. */
private const val Phone = "phone"

/** Said where the phone has no screen for choosing alarm sounds. */
private const val NoSoundPicker = "this phone has no screen for choosing alarm sounds"

/** Opens the system's picker of alarm sounds, with [current] selected. False where the phone has none. */
private fun chooseSound(context: Context, current: Uri, launch: (Intent) -> Unit): Boolean = try {
    launch(
        Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, phoneSound(context))
            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, current),
    )
    true
} catch (e: ActivityNotFoundException) {
    Log.w("AlarmForm", "no screen for choosing alarm sounds", e)
    false
}

/** The address the system's picker chose; null for silent. */
private fun picked(result: Intent): Uri? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) result.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
    else @Suppress("DEPRECATION") result.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
