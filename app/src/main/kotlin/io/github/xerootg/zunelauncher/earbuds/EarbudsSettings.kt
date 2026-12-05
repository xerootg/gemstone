package io.github.xerootg.zunelauncher.earbuds

import io.github.xerootg.zunelauncher.earbuds.capod.BudSetting
import io.github.xerootg.zunelauncher.earbuds.capod.EarbudModel
import io.github.xerootg.zunelauncher.earbuds.capod.ListeningMode

/**
 * One choice of a setting: the [value] a tap sends (for the mode cycle, the bit of the mode a tap
 * adds or takes out; see [changes]), its name, whether the set is at it now (null while that is not
 * known, so none looks chosen), and why it cannot be chosen (null when it can). A reason said once
 * above the rows, for the whole section or for the setting, is [saidAbove]: the row then only greys,
 * and keeps the reason for a screen reader.
 */
data class ValueRow(val value: Int, val label: String, val current: Boolean?, val blocked: String?, val saidAbove: Boolean = false)

/**
 * One setting as the earbuds page shows it: a line saying what it does, the one reason all its
 * choices share when there is one ([note]), then its choices.
 */
data class SettingGroup(val setting: BudSetting, val about: String, val rows: List<ValueRow>, val note: String? = null)

/** Each setting's short name, which a screen reader hears with each of its choices. */
fun settingName(setting: BudSetting): String = when (setting) {
    BudSetting.AllowOff -> "off among the modes"
    BudSetting.ModeCycle -> "press and hold modes"
    BudSetting.OneBudNoiseCancelling -> "noise cancelling with one earbud"
    BudSetting.AdaptiveStrength -> "adaptive strength"
    BudSetting.ConversationAwareness -> "conversation awareness"
    BudSetting.PersonalizedVolume -> "personalised volume"
    BudSetting.ToneVolume -> "the earbuds' own sounds"
    BudSetting.Microphone -> "microphone"
    BudSetting.PressSpeed -> "press speed"
    BudSetting.PressHold -> "press and hold length"
    BudSetting.VolumeSwipe -> "volume swipe"
    BudSetting.VolumeSwipeLength -> "volume swipe wait"
    BudSetting.CallControls -> "call controls"
    BudSetting.SleepDetection -> "sleep detection"
    BudSetting.ChargeLimit -> "optimised charge limit"
}

/** What each setting's line on the page says. */
fun settingAbout(setting: BudSetting): String = when (setting) {
    BudSetting.AllowOff -> "off among the modes: whether noise control can be turned off, here and by pressing and holding."
    BudSetting.ModeCycle -> "pressing and holding moves through these modes, and noise control above offers only these. tap one to add it or take it out."
    BudSetting.OneBudNoiseCancelling -> "noise cancelling with only one earbud in."
    BudSetting.AdaptiveStrength -> "in adaptive mode, how much of the noise around is kept out. the earbuds take a change only while one is in the ear, and none is kept here to send later."
    BudSetting.ConversationAwareness -> "lower the volume and let voices in while you speak."
    BudSetting.PersonalizedVolume -> "change the volume by what is around you."
    BudSetting.ToneVolume -> "how loud the earbuds' own sounds are."
    BudSetting.Microphone -> "which earbud's microphone is used."
    BudSetting.PressSpeed -> "how quickly two or three presses must follow each other."
    BudSetting.PressHold -> "how long to press and hold to change the noise control mode."
    BudSetting.VolumeSwipe -> "swipe to change the volume."
    BudSetting.VolumeSwipeLength -> "how long the earbuds wait between volume swipes, so a stray touch does not change it."
    BudSetting.CallControls -> "what presses do during a call."
    BudSetting.SleepDetection -> "pause when you fall asleep."
    BudSetting.ChargeLimit -> "optimised charge limit: learn your routine and stop charging at about four fifths, filling up before you usually need them."
}

/** The plain levels offered for adaptive strength (100 keeps out the most) and for the earbuds' own sounds. */
private val StrengthSteps = listOf(0 to "let the most in", 25 to "let more in", 50 to "in between", 75 to "keep more out", 100 to "keep the most out")
private val ToneSteps = listOf(BudSetting.MIN_TONE to "quietest", 25 to "quiet", 50 to "in between", 75 to "loud", 100 to "loudest")

// Each setting's choices, by the value each sends; the mode cycle's are worked out apart.
private fun choices(setting: BudSetting): List<Pair<Int, String>> = when (setting) {
    BudSetting.ModeCycle -> emptyList()
    BudSetting.AdaptiveStrength -> StrengthSteps
    BudSetting.ToneVolume -> ToneSteps
    BudSetting.Microphone -> listOf(0 to "chosen by the earbuds", 1 to "always the right one", 2 to "always the left one")
    BudSetting.PressSpeed -> listOf(0 to "default", 1 to "slower", 2 to "slowest")
    BudSetting.PressHold -> listOf(0 to "default", 1 to "shorter", 2 to "shortest")
    BudSetting.VolumeSwipeLength -> listOf(0 to "default", 1 to "longer", 2 to "longest")
    BudSetting.CallControls -> listOf(0 to "one press mutes, two hang up", 1 to "one press hangs up, two mute")
    else -> listOf(1 to "on", 0 to "off")
}

/**
 * Why none of the [model]'s settings besides noise control can be changed now, said once above
 * them, or null when they can (or there are none). While the set is not worn only the charge limit
 * can be changed, and the line says so.
 */
fun settingsLine(model: EarbudModel?, access: EarbudsAccess, connected: Boolean, link: LinkState, sdk: Int): String? {
    if (model == null || model.settings.isEmpty()) return null
    val headset = model.form == EarbudModel.Form.Headset
    val line = linkBlocked(headset, access, connected, link, sdk, needsEar = true, what = "these settings") ?: return null
    val earOnly = linkBlocked(headset, access, connected, link, sdk, needsEar = false) == null
    return if (earOnly && model.settings.any { !it.needsEar }) "$line the ${settingName(BudSetting.ChargeLimit)} can be changed either way." else line
}

/**
 * The settings the [model] takes besides noise control, in the page's order, each with its choices.
 * A set not yet recognised shows none, as nothing says which it takes. Every choice of a setting
 * is blocked alike while nothing can be changed (the reason said once, see [settingsLine]) or, for
 * a setting the set reports, until it has said how the setting stands (said once for the setting).
 * The three it never reports (see [BudSetting.echoed]) show the value last sent from this phone:
 * the mode cycle otherwise its default, "off among the modes" and adaptive strength otherwise
 * nothing marked, though they can be tapped, and off counts as allowed. Beyond that, adaptive
 * strength works only in adaptive mode (said once for the setting), and the mode cycle keeps at
 * least two modes, only modes the model has, and off only while off is allowed (said on each row).
 */
fun settingGroups(model: EarbudModel?, access: EarbudsAccess, connected: Boolean, link: LinkState, sdk: Int): List<SettingGroup> {
    model ?: return emptyList()
    val headset = model.form == EarbudModel.Form.Headset
    val open = link as? LinkState.Open
    return BudSetting.entries.filter { it in model.settings }.map { setting ->
        // The cycle as far as the model goes: the default holds adaptive, which not every model has.
        val now = open?.let { known(setting, it.settings) }?.let { if (setting == BudSetting.ModeCycle) it and offeredMask(model) else it }
        val section = linkBlocked(headset, access, connected, link, sdk, setting.needsEar)
        val note = when {
            section != null -> null
            now == null && setting.echoed -> "the earbuds have not said how this is set."
            setting == BudSetting.AdaptiveStrength && open?.mode != ListeningMode.Adaptive -> "works in adaptive mode. choose adaptive above to change it."
            else -> null
        }
        val shared = section ?: note
        val rows = if (setting == BudSetting.ModeCycle) {
            cycleRows(model, open, now, shared)
        } else {
            choices(setting).map { (value, label) -> ValueRow(value, label, now?.let { it == value }, shared, saidAbove = shared != null) }
        }
        SettingGroup(setting, settingAbout(setting), rows, note)
    }
}

/** How [setting] stands as far as is known from the link's [settings]: the mode cycle falls back to its default. */
fun known(setting: BudSetting, settings: Map<BudSetting, Int>): Int? =
    if (setting == BudSetting.ModeCycle) cycle(settings) else settings[setting]

private fun cycle(settings: Map<BudSetting, Int>): Int = settings[BudSetting.ModeCycle] ?: BudSetting.DEFAULT_CYCLE

/**
 * What a tap on a choice of [setting] with [value] sends, in order, worked out from the link's
 * [settings] at the moment of the tap so two quick taps build on each other; empty when the tap
 * would break a rule the rows show, as two taps quicker than the page can redraw might. A mode cycle
 * tap flips that mode's bit in the cycle, kept to the modes the [model] has; it is refused if it
 * would add a mode the model lacks, add off while off is not allowed, or leave fewer than two
 * modes. Turning "off among the modes" off first strikes off from the cycle, which the set may still
 * hold, so pressing and holding cannot land on off afterwards; should that leave fewer than two
 * modes, the cycle sent is every other mode the model has. On a model with no cycle setting the
 * cycle struck from is every mode.
 */
fun changes(model: EarbudModel, setting: BudSetting, value: Int, settings: Map<BudSetting, Int>): List<Pair<BudSetting, Int>> {
    val offered = offeredMask(model)
    val off = BudSetting.cycleBit(ListeningMode.Off)
    return when {
        setting == BudSetting.ModeCycle -> {
            val next = (cycle(settings) and offered) xor value
            val allowed = value and offered != 0 &&
                Integer.bitCount(next) >= 2 &&
                !(next and off != 0 && value == off && settings[BudSetting.AllowOff] == 0)
            if (allowed) listOf(setting to next) else emptyList()
        }
        setting == BudSetting.AllowOff && value == 0 -> {
            val from = if (BudSetting.ModeCycle in model.settings) cycle(settings) and offered else BudSetting.DEFAULT_CYCLE_WITH_OFF
            val struck = (from and off.inv()).takeIf { Integer.bitCount(it) >= 2 } ?: (offered and off.inv())
            listOf(BudSetting.ModeCycle to struck, setting to 0)
        }
        else -> listOf(setting to value)
    }
}

// A cycle bit for each noise control mode the [model] has.
private fun offeredMask(model: EarbudModel): Int =
    ListeningMode.entries.filter { modeOnModel(it, model) }.fold(0) { mask, mode -> mask or BudSetting.cycleBit(mode) }

/** The line under a level setting whose value lies between the choices offered, as when set elsewhere; null otherwise. */
fun betweenLine(group: SettingGroup, now: Int?): String? {
    if (now == null || group.rows.any { it.current == true }) return null
    return when (group.setting) {
        BudSetting.AdaptiveStrength, BudSetting.ToneVolume -> "now set between these, at $now in a hundred."
        else -> null
    }
}

// One row per mode, marked while it is in the cycle; a tap sends the cycle with that mode added or
// taken out, worked out when tapped (see [changes]).
private fun cycleRows(model: EarbudModel, open: LinkState.Open?, mask: Int?, shared: String?): List<ValueRow> {
    val offered = ListeningMode.entries.filter { modeOnModel(it, model) }
    val inCycle = offered.count { mask != null && mask and BudSetting.cycleBit(it) != 0 }
    return ListeningMode.entries.map { mode ->
        val bit = BudSetting.cycleBit(mode)
        val member = mask?.let { it and bit != 0 }
        val blocked = shared ?: when {
            mode !in offered -> "not on these earbuds."
            member == true && inCycle <= 2 -> "at least two modes stay in the cycle."
            member == false && mode == ListeningMode.Off && open?.allowOff == false -> "turn on \"off among the modes\" first."
            else -> null
        }
        ValueRow(bit, modeLabel(mode), member, blocked, saidAbove = shared != null)
    }
}
