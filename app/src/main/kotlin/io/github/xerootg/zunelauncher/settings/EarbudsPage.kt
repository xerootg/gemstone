package io.github.xerootg.zunelauncher.settings

import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.earbuds.Earbuds
import io.github.xerootg.zunelauncher.earbuds.EarbudsAccess
import io.github.xerootg.zunelauncher.earbuds.KeptKeys
import io.github.xerootg.zunelauncher.earbuds.LinkState
import io.github.xerootg.zunelauncher.earbuds.LinkUser
import io.github.xerootg.zunelauncher.earbuds.Part
import io.github.xerootg.zunelauncher.earbuds.PartLine
import io.github.xerootg.zunelauncher.earbuds.SettingGroup
import io.github.xerootg.zunelauncher.earbuds.betweenLine
import io.github.xerootg.zunelauncher.earbuds.capod.BudSetting
import io.github.xerootg.zunelauncher.earbuds.capod.Broadcast
import io.github.xerootg.zunelauncher.earbuds.capod.ListeningMode
import io.github.xerootg.zunelauncher.earbuds.earPauseRowBlocked
import io.github.xerootg.zunelauncher.earbuds.earbudsName
import io.github.xerootg.zunelauncher.earbuds.modeLabel
import io.github.xerootg.zunelauncher.earbuds.modeRows
import io.github.xerootg.zunelauncher.earbuds.partLines
import io.github.xerootg.zunelauncher.earbuds.settingGroups
import io.github.xerootg.zunelauncher.earbuds.settingName
import io.github.xerootg.zunelauncher.earbuds.settingsLine
import io.github.xerootg.zunelauncher.earbuds.withLinkBatteries
import io.github.xerootg.zunelauncher.ui.AllLines
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.ZuneText
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.zuneUnits
import kotlinx.coroutines.delay

/** How long a tapped noise control mode waits for the set to report it before the page says it did not. */
private const val ModeAnswerMs = 5_000L

/**
 * The earbuds page: what is needed first if anything is, the set's name, each part's battery and
 * whether each bud is in the ear, then noise control, the pause-when-out choice, the set's keys,
 * and last the set's other settings, the longest part. Every row stays in place, greyed, when it
 * cannot be used: with its reason under it, or said once above when many rows share it. The
 * settings stay on this one page because the direct connection they need is open only while this
 * page is up with the launcher in front, and only with a set connected; a page of its own for each
 * would close and reopen it on every step.
 */
@Composable
internal fun EarbudsPage(app: ZuneApp, requestAccess: () -> Unit) {
    val earbuds = app.earbuds
    val palette = LocalPalette.current
    val access by earbuds.access.collectAsState()
    val connected by earbuds.connected.collectAsState()
    val present by earbuds.present.collectAsState()
    val broadcast by earbuds.broadcast.collectAsState()
    val model by earbuds.model.collectAsState()
    val link by earbuds.link.state.collectAsState()
    val keysKept by earbuds.keysKept.collectAsState()
    val choicesKept by earbuds.choicesKept.collectAsState()
    val unrecognised by earbuds.unrecognised.collectAsState()
    // The permissions and Bluetooth can change in system screens while the launcher is away.
    LifecycleResumeEffect(Unit) {
        earbuds.refresh()
        onPauseOrDispose {}
    }
    LifecycleStartEffect(present, access) {
        // Lets go only of a hold this effect took, so it never spends another copy's hold.
        val held = present && access == EarbudsAccess.Granted
        if (held) earbuds.openLink(LinkUser.Page)
        onStopOrDispose { if (held) earbuds.closeLink(LinkUser.Page) }
    }

    val sdk = Build.VERSION.SDK_INT
    val nearby = sdk >= Build.VERSION_CODES.S
    SettingHint(
        when (access) {
            EarbudsAccess.NotGranted -> if (nearby) {
                "with nearby devices allowed, the launcher shows your airpods or beats while they are connected."
            } else {
                "with location allowed, the launcher shows your airpods or beats while they are connected. " +
                    "this version of android counts finding their broadcasts as location."
            }
            EarbudsAccess.BluetoothOff -> "bluetooth is off. turn it on to see your earbuds."
            EarbudsAccess.NoBluetooth -> "the launcher shows airpods or beats while they are connected, over bluetooth."
            EarbudsAccess.Granted -> {
                val state = if (connected) {
                    "the launcher shows your airpods or beats while they are connected."
                } else {
                    "connect your airpods or beats to see them here."
                }
                // Before Android 12 finding broadcasts also needs location turned on.
                if (nearby) state else "$state this version of android hears them only while location is on."
            }
        },
    )
    SettingRow(
        if (nearby) "allow nearby devices" else "allow location",
        blocked = when (access) {
            EarbudsAccess.NotGranted -> null
            EarbudsAccess.NoBluetooth -> "this phone has no bluetooth."
            EarbudsAccess.Granted, EarbudsAccess.BluetoothOff -> "already allowed."
        },
        onClick = requestAccess,
    )

    val facts = Modifier.padding(horizontal = zuneUnits(8f))
    // Never cut short: the page scrolls, and long model names wrap at large system font sizes.
    ZuneText(earbudsName(model).lowercase(), ZuneType.InfoMain, facts, maxLines = AllLines)
    if (connected) {
        for (line in partLines(model, withLinkBatteries(broadcast, model, link))) {
            ZuneText(batteryLine(line), ZuneType.SettingLine, facts, color = if (line.battery == null) palette.faint else palette.text, maxLines = AllLines)
        }
        for (line in earLines(broadcast)) ZuneText(line, ZuneType.SettingLine, facts, color = palette.text.copy(alpha = 0.6f), maxLines = AllLines)
    }
    if (present && unrecognised) {
        SettingHint("none of the broadcasts heard lately was your earbuds' own, so their batteries and whether they are worn cannot be shown. if this goes on, forget these earbuds below.")
    }
    Spacer(Modifier.height(zuneUnits(24f)))

    SettingHint("noise control")
    val rows = modeRows(model, access, present, link, sdk)
    val reported = (link as? LinkState.Open)?.mode
    // The mode last tapped, until the set reports it; whether it has waited too long; and a count
    // of taps, so tapping the same mode again starts the wait again.
    var asked by remember { mutableStateOf<ListeningMode?>(null) }
    var unanswered by remember { mutableStateOf(false) }
    var taps by remember { mutableIntStateOf(0) }
    val linkOpen = link is LinkState.Open
    // Taken, the connection gone, or the set reporting some other mode after the wait ran out:
    // the tap is settled and the set's own report stands.
    LaunchedEffect(taps, reported, linkOpen) {
        if (asked != null && (asked == reported || !linkOpen || unanswered)) {
            asked = null
            unanswered = false
        }
    }
    // The wait runs from the tap alone, so a report of another mode meanwhile does not extend it.
    LaunchedEffect(taps) {
        if (asked == null) return@LaunchedEffect
        delay(ModeAnswerMs)
        if (asked != null) unanswered = true
    }
    ChoiceGroup {
        for (row in rows) {
            // Until the set says its mode none is marked, so none looks chosen; a tapped mode is
            // marked at once, so the tap is seen while the set changes, and once the set has not
            // taken it in time the mode it reports is marked again.
            val selected = when {
                asked != null && !unanswered -> row.mode == asked
                reported != null -> row.current
                else -> null
            }
            SettingRow(row.label, selected = selected, blocked = row.blocked) {
                asked = row.mode
                unanswered = false
                taps++
                earbuds.setMode(row.mode)
            }
        }
    }
    asked?.let { mode ->
        SettingHint(
            if (unanswered) "the earbuds did not change to ${modeLabel(mode)}. try again." else "changing to ${modeLabel(mode)}…",
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    Spacer(Modifier.height(zuneUnits(24f)))

    SettingHint("pause this launcher's music when an earbud comes out of the ear, and play it again when it goes back in.")
    val pauseBlocked = earPauseRowBlocked(model, access, sdk)
    ChoiceGroup {
        for (choice in EarPauseChoices) {
            SettingRow(choice.label, selected = choice.value == app.prefs.earbudsPause, blocked = pauseBlocked) { app.prefs.chooseEarbudsPause(choice.value) }
        }
    }
    if (pauseBlocked == null && model == null) {
        SettingHint("until these earbuds have been recognised, nothing can tell when one comes out.")
    }
    Spacer(Modifier.height(zuneUnits(24f)))

    KeysSection(earbuds, present, keysKept, choicesKept, link, access)
    Spacer(Modifier.height(zuneUnits(24f)))

    if (model == null) {
        SettingHint("the earbuds' other settings show here once they have been recognised.")
    } else {
        BudSettings(earbuds, settingsLine(model, access, present, link, sdk), settingGroups(model, access, present, link, sdk), link)
    }
}

/**
 * The set's settings besides noise control: the one reason none can be changed, when there is one
 * ([line]), then each setting as a line saying what it does, its own reason when all its choices
 * share one, and its choices. A tap on a choice the set is not at sends it once; the set's own
 * report then stands.
 */
@Composable
private fun BudSettings(earbuds: Earbuds, line: String?, groups: List<SettingGroup>, link: LinkState) {
    val reported = (link as? LinkState.Open)?.settings.orEmpty()
    if (groups.isNotEmpty()) SettingHint("the earbuds' own settings")
    line?.let {
        SettingHint(it)
        Spacer(Modifier.height(zuneUnits(16f)))
    }
    for (group in groups) {
        SettingHint(group.about)
        group.note?.let { SettingHint(it) }
        val name = settingName(group.setting)
        // The mode cycle's rows may be on together, so they are not one choice among many.
        val multiple = group.setting == BudSetting.ModeCycle
        val rows: @Composable ColumnScope.() -> Unit = {
            for (row in group.rows) {
                // Choice names such as "one press hangs up, two mute" wrap rather than being cut short.
                SettingRow(
                    row.label,
                    selected = row.current,
                    blocked = row.blocked,
                    nameLines = AllLines,
                    checkbox = multiple,
                    showReason = !row.saidAbove,
                    context = name,
                ) {
                    if (multiple || row.current != true) earbuds.set(group.setting, row.value)
                }
            }
        }
        if (multiple) Column(content = rows) else ChoiceGroup(rows)
        betweenLine(group, reported[group.setting])?.let { SettingHint(it) }
        Spacer(Modifier.height(zuneUnits(24f)))
    }
}

/**
 * The set's keys: whether they are kept and what they give, and a row that deletes them with the
 * choices kept for the set. They are asked for each time this page connects, so a set that hands
 * them over has them kept again then. The line says what is so now: kept, asked for and not given,
 * forgotten, or not asked for at all because the connection cannot be made.
 */
@Composable
private fun KeysSection(earbuds: Earbuds, present: Boolean, keys: KeptKeys, choicesKept: Boolean, link: LinkState, access: EarbudsAccess) {
    val kept = keys != KeptKeys.None
    // Forgotten on this visit: the set handed them over before, so "not handed over" would be wrong.
    var forgotten by remember { mutableStateOf(false) }
    LaunchedEffect(kept) { if (kept) forgotten = false }
    val cannot = access != EarbudsAccess.Granted || link is LinkState.Failed
    // One paragraph, its first words naming the section, as the rows below it are only one.
    SettingHint(
        "your earbuds' keys: " + when {
            // Each key does its own part, and the battery key is used only on broadcasts the identity key has shown to be the set's.
            keys == KeptKeys.Both -> "kept, sealed on this phone and never backed up. with them the launcher goes only by your own earbuds, never another set nearby, and shows each battery to the percent."
            keys == KeptKeys.Identity -> "the identity key is kept, sealed on this phone and never backed up, so the launcher goes only by your own earbuds, never another set nearby. they have not handed over the key for exact batteries, so away from this page batteries show in tens; while this page is connected the earbuds report each to the percent themselves."
            keys == KeptKeys.Encryption -> "only the key for exact batteries is kept, sealed on this phone and never backed up. without the identity key the launcher cannot tell your earbuds' broadcasts from others nearby, so it cannot use it, and away from this page batteries show in tens; while this page is connected the earbuds report each to the percent themselves."
            forgotten -> "forgotten. they are asked for again the next time this page connects to the earbuds."
            cannot -> "without the connection the earbuds cannot hand them over, so batteries show in tens and a set of the same model nearby can be taken for yours."
            link is LinkState.Open -> "asked for, and not handed over so far. while this page is connected the earbuds report each battery to the percent themselves; elsewhere batteries show in tens and a set of the same model nearby can be taken for yours."
            else -> "while this page is connected to your earbuds it asks for their keys. with them the launcher knows your earbuds from others nearby and shows each battery to the percent."
        },
    )
    SettingRow(
        "forget these earbuds",
        blocked = when {
            !present -> "connect the earbuds to forget what is kept for them."
            !kept && !choicesKept -> "nothing is kept for these earbuds."
            else -> null
        },
        clickLabel = "delete their keys and kept choices",
    ) {
        forgotten = true
        earbuds.forgetKeys()
    }
    if (kept) SettingHint("forgetting deletes their keys and the choices kept for the settings they never report. the keys are asked for again the next time this page connects.")
}

/** One part's battery as a line: "left 80%", "left 80%, charging", or "case, no reading". */
private fun batteryLine(line: PartLine): String {
    val battery = line.battery ?: return "${line.name}, no reading"
    return "${line.name} ${battery.percent}%" + if (battery.charging == true) ", charging" else ""
}

/** Whether each bud is in the ear, or the headset worn, where the set says. */
private fun earLines(broadcast: Broadcast?): List<String> {
    if (broadcast == null) return emptyList()
    broadcast.worn?.let { return listOf(if (it) "being worn" else "not being worn") }
    return listOfNotNull(
        broadcast.leftInEar?.let { inEar(Part.Left, it) },
        broadcast.rightInEar?.let { inEar(Part.Right, it) },
    )
}

private fun inEar(part: Part, inEar: Boolean) = (if (part == Part.Left) "left" else "right") + if (inEar) " in the ear" else " out of the ear"
