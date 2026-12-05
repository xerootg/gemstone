package io.github.xerootg.zunelauncher.settings

import android.os.Build
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.earbuds.EarbudsAccess
import io.github.xerootg.zunelauncher.earbuds.LinkState
import io.github.xerootg.zunelauncher.earbuds.Part
import io.github.xerootg.zunelauncher.earbuds.PartLine
import io.github.xerootg.zunelauncher.earbuds.capod.Broadcast
import io.github.xerootg.zunelauncher.earbuds.capod.EarbudModel
import io.github.xerootg.zunelauncher.earbuds.capod.ListeningMode
import io.github.xerootg.zunelauncher.earbuds.earPauseRowBlocked
import io.github.xerootg.zunelauncher.earbuds.earbudsName
import io.github.xerootg.zunelauncher.earbuds.modeLabel
import io.github.xerootg.zunelauncher.earbuds.modeRows
import io.github.xerootg.zunelauncher.earbuds.partLines
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.ZuneText
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.zuneUnits
import kotlinx.coroutines.delay

/** How long a tapped noise control mode waits for the set to report it before the page says it did not. */
private const val ModeAnswerMs = 5_000L

/**
 * The earbuds page: what is needed first if anything is, the set's name, each part's battery and
 * whether each bud is in the ear, then noise control and the pause-when-out choice. Every row
 * stays in place, greyed with the reason, when it cannot be used. The direct connection noise
 * control needs is open only while this page is up with the launcher in front, and only with a
 * set connected whose model takes noise control.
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
    // The permissions and Bluetooth can change in system screens while the launcher is away.
    LifecycleResumeEffect(Unit) {
        earbuds.refresh()
        onPauseOrDispose {}
    }
    // Keyed on whether the model takes noise control too: once the first broadcast names a model
    // that does, after one remembered that does not, the connection opens.
    val takesNoise = model?.noise != EarbudModel.Noise.None
    LifecycleStartEffect(present, access, takesNoise) {
        if (present && access == EarbudsAccess.Granted && takesNoise) earbuds.openLink()
        onStopOrDispose { earbuds.closeLink() }
    }

    val nearby = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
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
            EarbudsAccess.Granted -> if (connected) {
                "the launcher shows your airpods or beats while they are connected."
            } else {
                "connect your airpods or beats to see them here."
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
    ZuneText(earbudsName(model).lowercase(), ZuneType.InfoMain, facts)
    if (connected) {
        for (line in partLines(model, broadcast)) {
            ZuneText(batteryLine(line), ZuneType.SettingLine, facts, color = if (line.battery == null) palette.faint else palette.text)
        }
        for (line in earLines(broadcast)) ZuneText(line, ZuneType.SettingLine, facts, color = palette.text.copy(alpha = 0.6f))
    }
    Spacer(Modifier.height(zuneUnits(24f)))

    SettingHint("noise control")
    val rows = modeRows(model, access, present, link)
    val reported = (link as? LinkState.Open)?.mode
    // The mode last tapped, until the set reports it; and whether it has waited too long.
    var asked by remember { mutableStateOf<ListeningMode?>(null) }
    var unanswered by remember { mutableStateOf(false) }
    val linkOpen = link is LinkState.Open
    LaunchedEffect(asked, reported, linkOpen) {
        unanswered = false
        if (asked == null) return@LaunchedEffect
        if (asked == reported || !linkOpen) {
            asked = null
            return@LaunchedEffect
        }
        delay(ModeAnswerMs)
        unanswered = true
    }
    ChoiceGroup {
        for (row in rows) {
            // Until the set says its mode none is marked, so none looks chosen; a tapped mode is
            // marked at once, so the tap is seen while the set changes.
            val selected = when {
                asked != null -> row.mode == asked
                reported != null -> row.current
                else -> null
            }
            SettingRow(row.label, selected = selected, blocked = row.blocked) {
                asked = row.mode
                earbuds.setMode(row.mode)
            }
        }
    }
    asked?.let { mode ->
        SettingHint(if (unanswered) "the earbuds did not change to ${modeLabel(mode)}. try again." else "changing to ${modeLabel(mode)}…")
    }
    Spacer(Modifier.height(zuneUnits(24f)))

    SettingHint("pause this launcher's music when an earbud comes out of the ear, and play it again when it goes back in.")
    val pauseBlocked = earPauseRowBlocked(model, access)
    ChoiceGroup {
        for (choice in EarPauseChoices) {
            SettingRow(choice.label, selected = choice.value == app.prefs.earbudsPause, blocked = pauseBlocked) { app.prefs.chooseEarbudsPause(choice.value) }
        }
    }
    if (pauseBlocked == null && model == null) {
        SettingHint("until these earbuds have been recognised, nothing can tell when one comes out.")
    }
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
