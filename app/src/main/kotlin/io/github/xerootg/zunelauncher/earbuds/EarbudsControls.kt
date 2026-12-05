package io.github.xerootg.zunelauncher.earbuds

import io.github.xerootg.zunelauncher.earbuds.capod.Battery
import io.github.xerootg.zunelauncher.earbuds.capod.Broadcast
import io.github.xerootg.zunelauncher.earbuds.capod.EarbudModel
import io.github.xerootg.zunelauncher.earbuds.capod.ListeningMode

/** Whether the earbuds feature can run, and if not, why. */
enum class EarbudsAccess { Granted, NotGranted, BluetoothOff, NoBluetooth }

/** The first Android version (17) that lets apps open the direct connection noise control needs. */
const val ChannelSdk = 37

/** The first Android version (12) whose permission for finding nearby devices is not location. */
private const val NearbySdk = 31

/** Why the feature cannot run on Android [sdk], in one line for a row it blocks; null when it can. */
fun accessLine(access: EarbudsAccess, sdk: Int): String? = when (access) {
    EarbudsAccess.Granted -> null
    EarbudsAccess.NotGranted -> if (sdk >= NearbySdk) "needs the nearby devices permission." else "needs the location permission."
    EarbudsAccess.BluetoothOff -> "bluetooth is off."
    EarbudsAccess.NoBluetooth -> "this phone has no bluetooth."
}

/** The direct connection that noise control needs, as the earbuds page sees it. */
sealed interface LinkState {
    /** Not asked for: the page is not open, or the set takes no noise control. */
    data object Closed : LinkState

    data object Opening : LinkState

    /**
     * Open. [mode] is the set's noise control once it has said; [allowOff] whether it lets
     * "off" be chosen, null until it says; [anyInEar] whether a bud is worn, null until it says.
     */
    data class Open(val mode: ListeningMode? = null, val allowOff: Boolean? = null, val anyInEar: Boolean? = null) : LinkState

    /** It could not be opened, for [why]. */
    data class Failed(val why: LinkFailure) : LinkState
}

/** Why the direct connection could not be opened. */
enum class LinkFailure {
    /** This phone's Bluetooth would not open it to another app. */
    PhoneCannot,

    /** The set did not answer, or turned the session down. */
    NoAnswer,
}

/** One noise control row: its mode, its name, whether it is the set's mode now, and why it cannot be chosen (null when it can). */
data class ModeRow(val mode: ListeningMode, val label: String, val current: Boolean, val blocked: String?)

/** The name each noise control mode shows. */
fun modeLabel(mode: ListeningMode): String = when (mode) {
    ListeningMode.Off -> "off"
    ListeningMode.NoiseCancelling -> "noise cancelling"
    ListeningMode.Transparency -> "transparency"
    ListeningMode.Adaptive -> "adaptive"
}

/**
 * The noise control rows, always all four in the same order. Each says why it cannot be chosen:
 * the [model] has no such mode (a set not known is taken to have the plain three), Android [sdk]
 * is too old to open the connection (said before any set connects, as nothing would change it),
 * the feature has no [access], the set is not [connected], the connection is opening or failed,
 * the set is not worn (it changes mode only in the ear), or "off" is left out by the set's own
 * setting.
 */
fun modeRows(model: EarbudModel?, access: EarbudsAccess, connected: Boolean, link: LinkState, sdk: Int): List<ModeRow> {
    val noise = model?.noise ?: EarbudModel.Noise.Basic
    val headset = model?.form == EarbudModel.Form.Headset
    val open = link as? LinkState.Open
    val shared = when {
        noise == EarbudModel.Noise.None -> "${model?.label ?: "these earbuds"} have no noise control."
        sdk < ChannelSdk -> failureLine(LinkFailure.PhoneCannot, sdk)
        access != EarbudsAccess.Granted -> accessLine(access, sdk)
        !connected -> "connect the earbuds to change this."
        link is LinkState.Failed -> failureLine(link.why, sdk)
        open == null -> "connecting to the earbuds…"
        open.anyInEar == false -> if (headset) "put the headphones on to change this." else "put an earbud in to change this."
        else -> null
    }
    return ListeningMode.entries.map { mode ->
        val blocked = shared ?: when {
            mode == ListeningMode.Adaptive && noise != EarbudModel.Noise.Adaptive -> "not on these earbuds."
            mode == ListeningMode.Transparency && noise == EarbudModel.Noise.CancelOnly -> "not on these earbuds."
            mode == ListeningMode.Off && open?.allowOff == false -> "left out in the earbuds' own settings."
            else -> null
        }
        ModeRow(mode, modeLabel(mode), current = open?.mode == mode, blocked = blocked)
    }
}

/** Why the connection failed on Android [sdk], in one line. */
fun failureLine(why: LinkFailure, sdk: Int): String = when (why) {
    LinkFailure.PhoneCannot -> if (sdk < ChannelSdk) {
        "this version of android does not let apps make the connection this needs; android 17 does."
    } else {
        "this phone's bluetooth refused the connection this needs."
    }
    LinkFailure.NoAnswer -> "the earbuds did not take the connection this needs. open this page again to retry."
}

/** Why the pause-when-out setting cannot be used, or null when it can: the [model] must say when it is worn. */
fun earPauseBlocked(model: EarbudModel?): String? =
    if (model != null && !model.earDetection) "${model.label} do not say when they are worn." else null

/** Why the pause-when-out choices cannot be used on the page: the [model] cannot tell, or the feature has no [access] on Android [sdk]. */
fun earPauseRowBlocked(model: EarbudModel?, access: EarbudsAccess, sdk: Int): String? = earPauseBlocked(model) ?: accessLine(access, sdk)

/** One part's battery for a line: its name and its charge, or null when there is no reading. */
data class PartLine(val part: Part, val name: String, val battery: Battery?)

/**
 * The parts a set shows, in order: left, right and case for buds, the one battery for a headset.
 * What the [broadcast] reads decides, when it reads any battery, so a set not known by its model
 * shows the parts it has rather than those of a model remembered from before; else the [model].
 */
fun partLines(model: EarbudModel?, broadcast: Broadcast?): List<PartLine> {
    val budsRead = broadcast != null && (broadcast.left != null || broadcast.right != null || broadcast.case != null)
    val headset = when {
        broadcast?.headset != null -> true
        budsRead -> false
        else -> model?.form == EarbudModel.Form.Headset
    }
    return if (headset) {
        listOf(PartLine(Part.Headset, "battery", broadcast?.headset))
    } else {
        listOf(
            PartLine(Part.Left, "left", broadcast?.left),
            PartLine(Part.Right, "right", broadcast?.right),
            PartLine(Part.Case, "case", broadcast?.case),
        )
    }
}

/** A part's charge in plain form, "80%", or null when there is no reading. */
fun percentText(battery: Battery?): String? = battery?.let { "${it.percent}%" }

/** The lower of the two buds' charge, or the headset's, for the line on now playing; null with no reading. */
fun lowestBud(broadcast: Broadcast?): Int? {
    if (broadcast == null) return null
    broadcast.headset?.let { return it.percent }
    return listOfNotNull(broadcast.left?.percent, broadcast.right?.percent).minOrNull()
}

/** What the set is called: its model's name, or plain "earbuds" for one not known. */
fun earbudsName(model: EarbudModel?): String = model?.label ?: "earbuds"
