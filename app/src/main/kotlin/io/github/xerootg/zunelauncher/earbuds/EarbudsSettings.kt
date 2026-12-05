package io.github.xerootg.zunelauncher.earbuds

import io.github.xerootg.zunelauncher.earbuds.capod.BudSetting
import io.github.xerootg.zunelauncher.earbuds.capod.EarbudModel
import io.github.xerootg.zunelauncher.earbuds.capod.ListeningMode

/**
 * One choice of a setting: the [value] a tap sends, its name, whether the set is at it now (null
 * while the set has not said, so none looks chosen), and why it cannot be chosen (null when it can).
 */
data class ValueRow(val value: Int, val label: String, val current: Boolean?, val blocked: String?)

/** One setting as the earbuds page shows it: a line saying what it does, then its choices. */
data class SettingGroup(val setting: BudSetting, val about: String, val rows: List<ValueRow>)

/** What each setting's line on the page says. */
fun settingAbout(setting: BudSetting): String = when (setting) {
    BudSetting.AllowOff -> "off among the modes: whether noise control can be turned off, here and by pressing and holding."
    BudSetting.ModeCycle -> "pressing and holding moves through these modes. tap one to add it or take it out."
    BudSetting.OneBudNoiseCancelling -> "noise cancelling with only one earbud in."
    BudSetting.AdaptiveStrength -> "in adaptive mode, how much of the noise around is kept out."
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
 * The settings the [model] takes besides noise control, in the page's order, each with its choices.
 * A set not yet recognised shows none, as nothing says which it takes. Every choice of a setting
 * is blocked alike while nothing can be changed (see [linkBlocked]) or the set has not said how the
 * setting stands; beyond that, adaptive strength works only in adaptive mode, and the mode cycle
 * keeps at least two modes, only modes the model has, and off only while off is allowed.
 */
fun settingGroups(model: EarbudModel?, access: EarbudsAccess, connected: Boolean, link: LinkState, sdk: Int): List<SettingGroup> {
    model ?: return emptyList()
    val headset = model.form == EarbudModel.Form.Headset
    val open = link as? LinkState.Open
    return BudSetting.entries.filter { it in model.settings }.map { setting ->
        val now = open?.settings?.get(setting)
        val shared = linkBlocked(headset, access, connected, link, sdk, setting.needsEar)
            ?: if (now == null) "the earbuds have not said how this is set." else null
        val rows = if (setting == BudSetting.ModeCycle) {
            cycleRows(model, open, now, shared)
        } else {
            val own = if (setting == BudSetting.AdaptiveStrength && open?.mode != ListeningMode.Adaptive) {
                "works in adaptive mode. choose adaptive above to change it."
            } else {
                null
            }
            choices(setting).map { (value, label) -> ValueRow(value, label, now?.let { it == value }, shared ?: own) }
        }
        SettingGroup(setting, settingAbout(setting), rows)
    }
}

/** The line under a level setting whose value lies between the choices offered, as when set elsewhere; null otherwise. */
fun betweenLine(group: SettingGroup, now: Int?): String? {
    if (now == null || group.rows.any { it.current == true }) return null
    return when (group.setting) {
        BudSetting.AdaptiveStrength, BudSetting.ToneVolume -> "now set between these, at $now in a hundred."
        else -> null
    }
}

// One row per mode, marked while it is in the cycle; a tap sends the cycle with that mode added or
// taken out.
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
        ValueRow((mask ?: 0) xor bit, modeLabel(mode), member, blocked)
    }
}
