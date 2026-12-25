package io.github.xerootg.gemstone.settings

import android.os.Build
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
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
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.earbuds.CONNECTING
import io.github.xerootg.gemstone.earbuds.Earbuds
import io.github.xerootg.gemstone.earbuds.EarbudsAccess
import io.github.xerootg.gemstone.earbuds.KeptKeys
import io.github.xerootg.gemstone.earbuds.LinkState
import io.github.xerootg.gemstone.earbuds.LinkUser
import io.github.xerootg.gemstone.earbuds.PartLine
import io.github.xerootg.gemstone.earbuds.SettingGroup
import io.github.xerootg.gemstone.earbuds.betweenLine
import io.github.xerootg.gemstone.earbuds.capod.BudSetting
import io.github.xerootg.gemstone.earbuds.capod.ListeningMode
import io.github.xerootg.gemstone.earbuds.earLines
import io.github.xerootg.gemstone.earbuds.earPauseRowBlocked
import io.github.xerootg.gemstone.earbuds.earbudsName
import io.github.xerootg.gemstone.earbuds.modeIcon
import io.github.xerootg.gemstone.earbuds.modeLabel
import io.github.xerootg.gemstone.earbuds.capod.EarbudModel
import io.github.xerootg.gemstone.ui.Dimmed
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GlyphMark
import io.github.xerootg.gemstone.ui.RowPicture
import io.github.xerootg.gemstone.earbuds.modeRows
import io.github.xerootg.gemstone.earbuds.partLines
import io.github.xerootg.gemstone.earbuds.settingGroups
import io.github.xerootg.gemstone.earbuds.settingName
import io.github.xerootg.gemstone.earbuds.settingsLine
import io.github.xerootg.gemstone.earbuds.withLinkBatteries
import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.Explain
import io.github.xerootg.gemstone.ui.GroupGap
import io.github.xerootg.gemstone.ui.Heading
import io.github.xerootg.gemstone.ui.waiting
import kotlinx.coroutines.delay
import io.github.xerootg.gemstone.ui.SettingRow
import io.github.xerootg.gemstone.ui.ChoiceGroup
import io.github.xerootg.gemstone.ui.ChoiceOption
import io.github.xerootg.gemstone.ui.onOffLine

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
internal fun EarbudsPage(app: GemApp, requestAccess: () -> Unit) {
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
    Explain(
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

    val facts = Modifier.padding(horizontal = gemUnits(8f))
    // Never cut short: the page scrolls, and long model names wrap at large system font sizes.
    GemText(earbudsName(model).lowercase(), GemType.InfoMain, facts, maxLines = AllLines)
    if (connected) {
        // One merged reading for both: a broadcast the link shows is another set's gives neither batteries nor worn state.
        val shown = withLinkBatteries(broadcast, model, link)
        for (line in partLines(model, shown)) {
            GemText(batteryLine(line), GemType.SettingLine, facts, color = if (line.battery == null) palette.faint else palette.text, maxLines = AllLines)
        }
        for (line in earLines(shown)) GemText(line, GemType.SettingLine, facts, color = palette.text.copy(alpha = Dimmed), maxLines = AllLines)
    }
    if (present && unrecognised) {
        Explain("none of the broadcasts heard lately was your earbuds' own, so their batteries and whether they are worn cannot be shown. if this goes on, forget these earbuds below.")
    }

    Heading("noise control", gap = GroupGap)
    NoiseModeChoices(earbuds, model, access, present, link, sdk)

    Heading("pause when an earbud comes out", gap = GroupGap)
    Explain("this launcher's music pauses, and plays again when the earbud goes back in.", top = 4f)
    val pauseBlocked = earPauseRowBlocked(model, access, sdk)
    ChoiceGroup(EarPauseChoices.map { ChoiceOption(it.value, it.label, blocked = pauseBlocked) }, app.prefs.earbudsPause, onChoose = app.prefs::chooseEarbudsPause)
    if (pauseBlocked == null && model == null) {
        Explain("until these earbuds have been recognised, nothing can tell when one comes out.")
    }

    KeysSection(earbuds, present, keysKept, choicesKept, link, access)

    if (model == null) {
        Explain("the earbuds' other settings show here once they have been recognised.", top = GroupGap)
    } else {
        BudSettings(earbuds, settingsLine(model, access, present, link, sdk), settingGroups(model, access, present, link, sdk), link)
    }
}

/**
 * The set's settings besides noise control: the one reason none can be changed, when there is one
 * ([line]), then each setting under its name, with a line saying what it does, its own reason
 * when all its choices share one, and its choices. A tap on a choice the set is not at sends it
 * once; the set's own report then stands.
 */
@Composable
private fun BudSettings(earbuds: Earbuds, line: String?, groups: List<SettingGroup>, link: LinkState) {
    val reported = (link as? LinkState.Open)?.settings.orEmpty()
    shownReason(line)?.let { Explain(it, top = GroupGap) }
    for (group in groups) {
        val name = settingName(group.setting)
        Heading(name, gap = GroupGap)
        Explain(group.about, top = 4f)
        group.note?.let { Explain(it, top = 4f) }
        if (group.setting == BudSetting.ModeCycle) {
            // The mode cycle's rows may be on together, so they are not one choice among many:
            // each says whether it is on, and a tap adds it or takes it out.
            for (row in group.rows) {
                SettingRow(
                    row.label,
                    checked = row.current,
                    blocked = shownReason(row.blocked),
                    nameLines = AllLines,
                    showReason = !row.saidAbove,
                    context = name,
                    detail = row.current?.let { onOffLine(it) },
                ) { earbuds.set(group.setting, row.value) }
            }
        } else {
            // Choice names such as "one press hangs up, two mute" wrap rather than being cut short.
            // The set's own report marks the choice, so a value set elsewhere between two marks none.
            val current = reported[group.setting]
            ChoiceGroup(
                group.rows.map { ChoiceOption(it.value, it.label, blocked = shownReason(it.blocked), showReason = !it.saidAbove) },
                chosen = current,
                context = name,
                nameLines = AllLines,
            ) { value -> if (value != current) earbuds.set(group.setting, value) }
        }
        betweenLine(group, reported[group.setting])?.let { Explain(it) }
    }
}

/** A reason as the page shows it: the connection still opening is a wait, and counts its dots. */
private fun shownReason(line: String?): CharSequence? = if (line == CONNECTING) waiting(line) else line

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
    Heading("your earbuds' keys", gap = GroupGap)
    Explain(
        when {
            // Each key does its own part, and the battery key is used only on broadcasts the identity key has shown to be the set's.
            keys == KeptKeys.Both -> "kept, sealed on this phone and never backed up. with them the launcher goes only by your own earbuds, never another set nearby, and shows each battery to the percent."
            keys == KeptKeys.Identity -> "the identity key is kept, sealed on this phone and never backed up, so the launcher goes only by your own earbuds, never another set nearby. they have not handed over the key for exact batteries, so batteries show in tens except while this page is connected, when the earbuds report each to the percent themselves."
            keys == KeptKeys.Encryption -> "only the key for exact batteries is kept, sealed on this phone and never backed up. without the identity key the launcher cannot tell your earbuds' broadcasts from others nearby, so it cannot use it, and batteries show in tens except while this page is connected, when the earbuds report each to the percent themselves."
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
    if (kept) Explain("forgetting deletes their keys and the choices kept for the settings they never report. the keys are asked for again the next time this page connects.")
}

/** One part's battery as a line: "left 80%", "left 80%, charging", or "case, no reading". */
private fun batteryLine(line: PartLine): String {
    val battery = line.battery ?: return "${line.name}, no reading"
    return "${line.name} ${battery.percent}%" + if (battery.charging == true) ", charging" else ""
}

/**
 * A set's noise control modes as rows, each with its icon before its name, so the round control
 * on now playing can be read from them; a tap asks the set for that mode. Used on the earbuds page
 * and on the playback page, each of which holds the set's direct connection open while it is up.
 */
@Composable
internal fun NoiseModeChoices(earbuds: Earbuds, model: EarbudModel?, access: EarbudsAccess, present: Boolean, link: LinkState, sdk: Int) {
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
    // Until the set says its mode none is marked, so none looks chosen; a tapped mode is marked at
    // once, so the tap is seen while the set changes, and once the set has not taken it in time the
    // mode it reports is marked again.
    ChoiceGroup(
        rows.map { ChoiceOption(it.mode, it.label, blocked = shownReason(it.blocked), leading = { ModeMark(it.mode) }) },
        chosen = if (asked != null && !unanswered) asked else reported,
    ) { mode ->
        asked = mode
        unanswered = false
        taps++
        earbuds.setMode(mode)
    }
    asked?.let { mode ->
        Explain(
            if (unanswered) "the earbuds did not change to ${modeLabel(mode)}. try again." else waiting("changing to ${modeLabel(mode)}…"),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/** A mode's icon as a row shows it before the name. */
@Composable
internal fun ModeMark(mode: ListeningMode) = NoiseMark(modeIcon(mode))

/**
 * A noise control icon in a row picture's room. Drawn larger than the room, overflowing it evenly,
 * since an icon fills only the middle of its box (its radius is 0.17 of it, made for a ring round
 * it) and these icons' waves reach 1.6 radii out, so they end up just inside the room.
 */
@Composable
internal fun NoiseMark(icon: GemIcon) {
    val drawn = gemUnits(RowPicture * NoiseMarkScale)
    Box(Modifier.size(gemUnits(RowPicture)), contentAlignment = Alignment.Center) {
        GlyphMark(icon, drawn, LocalPalette.current.text, Modifier.requiredSize(drawn))
    }
}

private const val NoiseMarkScale = 1.8f
