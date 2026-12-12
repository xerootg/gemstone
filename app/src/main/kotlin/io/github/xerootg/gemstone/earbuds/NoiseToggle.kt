package io.github.xerootg.gemstone.earbuds

import io.github.xerootg.gemstone.earbuds.capod.BudSetting
import io.github.xerootg.gemstone.earbuds.capod.EarbudModel
import io.github.xerootg.gemstone.earbuds.capod.ListeningMode

/**
 * How long a tap on now playing's noise control waits for the set to report the mode it asked
 * for. Further taps are ignored meanwhile, so they do not stack up while the set changes; once it
 * runs out, the mode the set reports is shown again.
 */
const val ModeTapWaitMs = 2_000L

/**
 * The modes pressing and holding a stem moves through, in their fixed order: the cycle chosen on
 * the earbuds page (sent from this phone, as sets never report it), or the one sets come with
 * while none has been sent, kept to the modes the [model] has, as the earbuds page shows it. Where
 * the model has no cycle setting, or the cycle would leave fewer than two modes, every mode the
 * model has stands in. Off is left out while the set's own setting ([LinkState.Open.allowOff])
 * leaves it out of the modes.
 */
fun noiseCycle(model: EarbudModel?, open: LinkState.Open): List<ListeningMode> {
    val offered = ListeningMode.entries.filter { modeOnModel(it, model) && (it != ListeningMode.Off || open.allowOff != false) }
    if (model?.settings?.contains(BudSetting.ModeCycle) != true) return offered
    val chosen = open.settings[BudSetting.ModeCycle] ?: BudSetting.DEFAULT_CYCLE
    return offered.filter { chosen and BudSetting.cycleBit(it) != 0 }.takeIf { it.size >= 2 } ?: offered
}

/**
 * The mode a tap moves to from [current]: the next one in [cycle] after it, round to the start.
 * A mode not in the cycle, as when it was chosen on the earbuds page, moves to the next of the
 * cycle's modes in the fixed order. Null when there is nowhere else to go.
 */
fun nextMode(current: ListeningMode, cycle: List<ListeningMode>): ListeningMode? {
    val order = ListeningMode.entries
    val start = order.indexOf(current)
    return (1 until order.size).map { order[(start + it) % order.size] }.firstOrNull { it in cycle }
}

/**
 * Now playing's noise control: the [mode] the set reports, the one a tap moves to ([next]), and
 * why it cannot be changed now ([blocked], said beside the greyed control), or null when it can.
 */
data class NoiseToggle(val mode: ListeningMode, val next: ListeningMode, val blocked: String?)

/**
 * Whether a set that may offer noise control is connected right now ([present]) with [access]:
 * its model is not one known to have none. Now playing's control can show only then, so the page
 * keeps room for it from this alone, before the set has said which mode it is in.
 */
fun noiseSetConnected(present: Boolean, access: EarbudsAccess, model: EarbudModel?): Boolean =
    present && access == EarbudsAccess.Granted && model?.noise != EarbudModel.Noise.None

/**
 * What now playing shows for noise control, or null for nothing at all: only while a supported
 * set is connected right now ([present]) with [access], its model is not one without noise
 * control, the direct connection ([link]) is open and the set has said which mode it is in, and a
 * tap has another mode to go to. A set not worn holds such changes back, so the control is then
 * greyed with the reason.
 */
fun noiseToggle(present: Boolean, access: EarbudsAccess, model: EarbudModel?, link: LinkState, sdk: Int): NoiseToggle? {
    if (!noiseSetConnected(present, access, model)) return null
    val open = link as? LinkState.Open ?: return null
    val mode = open.mode ?: return null
    // One mode alone leaves nothing to toggle between, whichever mode the set reports now.
    val cycle = noiseCycle(model, open).takeIf { it.size >= 2 } ?: return null
    val next = nextMode(mode, cycle) ?: return null
    val headset = model?.form == EarbudModel.Form.Headset
    return NoiseToggle(mode, next, linkBlocked(headset, access, connected = true, link, sdk, needsEar = true, what = "noise control"))
}

/**
 * A mode asked for by a tap and not yet settled: [target] the mode asked for, [from] the mode the
 * set reported when tapped, [atMs] when.
 */
data class ModeTap(val target: ListeningMode, val from: ListeningMode, val atMs: Long) {
    /**
     * Whether the tap is over: the set reported any mode but the one it was in ([reported], null
     * once the connection is gone), so a change made on the stem meanwhile wins too; or the wait
     * ran out, as when the set refused.
     */
    fun settled(reported: ListeningMode?, nowMs: Long): Boolean = reported != from || nowMs - atMs >= ModeTapWaitMs
}

/**
 * What a tap at [nowMs] asks for, given the tap still [pending] and the [toggle] as shown: a new
 * [ModeTap], or null when it is ignored, as while the last one is unsettled or the control is greyed.
 */
fun tapMode(pending: ModeTap?, toggle: NoiseToggle, nowMs: Long): ModeTap? {
    if (toggle.blocked != null) return null
    if (pending != null && !pending.settled(toggle.mode, nowMs)) return null
    return ModeTap(toggle.next, toggle.mode, nowMs)
}

/** The mode the control shows: the one a [pending] tap asked for until it settles, else the [reported] one. */
fun shownMode(pending: ModeTap?, reported: ListeningMode, nowMs: Long): ListeningMode =
    pending?.takeUnless { it.settled(reported, nowMs) }?.target ?: reported

/**
 * What a screen reader says for the control: [noiseToggleLabel] names it and what a tap does or
 * why it cannot, and [noiseToggleState] the mode shown, kept apart so a change of mode, on the stem
 * as much as by a tap, is spoken while focus rests on the control.
 */
fun noiseToggleLabel(toggle: NoiseToggle): String =
    "noise control; " + (toggle.blocked ?: "tap for ${modeLabel(toggle.next)}")

/** The mode the control shows, for a screen reader: see [noiseToggleLabel]. */
fun noiseToggleState(shown: ListeningMode, changing: Boolean): String =
    if (changing) "changing to ${modeLabel(shown)}" else modeLabel(shown)
