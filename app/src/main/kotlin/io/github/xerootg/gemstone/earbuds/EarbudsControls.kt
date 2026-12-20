package io.github.xerootg.gemstone.earbuds

import io.github.xerootg.gemstone.earbuds.capod.AapEvent
import io.github.xerootg.gemstone.earbuds.capod.Battery
import io.github.xerootg.gemstone.earbuds.capod.Broadcast
import io.github.xerootg.gemstone.earbuds.capod.BudSetting
import io.github.xerootg.gemstone.earbuds.capod.EarbudModel
import io.github.xerootg.gemstone.earbuds.capod.ListeningMode

/** Whether the earbuds feature can run, and if not, why. */
enum class EarbudsAccess { Granted, NotGranted, BluetoothOff, NoBluetooth }

/** The first Android version (12) whose permission for finding nearby devices is not location. */
private const val NearbySdk = 31

/** Why the feature cannot run on Android [sdk], in one line for a row it blocks; null when it can. */
fun accessLine(access: EarbudsAccess, sdk: Int): String? = when (access) {
    EarbudsAccess.Granted -> null
    EarbudsAccess.NotGranted -> if (sdk >= NearbySdk) "needs the nearby devices permission." else "needs the location permission."
    EarbudsAccess.BluetoothOff -> "bluetooth is off."
    EarbudsAccess.NoBluetooth -> "this phone has no bluetooth."
}

/** The screens that open the direct connection while they are up: the earbuds page, now playing for its noise control, and the playback page. */
enum class LinkUser { Page, NowPlaying, Playback }

/** The direct connection that noise control needs, as the earbuds page and now playing see it. */
sealed interface LinkState {
    /** Not asked for: neither the earbuds page nor now playing is up, or no set is connected. */
    data object Closed : LinkState

    data object Opening : LinkState

    /**
     * Open. [mode] is the set's noise control once it has said; [settings] its other settings in
     * plain terms (see [BudSetting]), each once it has said or been changed from here; [anyInEar]
     * whether a bud is worn, null until it says; [batteries] each part's charge to the percent, the
     * last reading of each part kept until the set says it is out of reach, null until the set first
     * reports them.
     */
    data class Open(
        val mode: ListeningMode? = null,
        val settings: Map<BudSetting, Int> = emptyMap(),
        val anyInEar: Boolean? = null,
        val batteries: AapEvent.Batteries? = null,
    ) : LinkState {
        /** Whether the set lets "off" be chosen, null until it says. */
        val allowOff: Boolean? get() = settings[BudSetting.AllowOff]?.let { it != 0 }
    }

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

/** Whether the [model] has noise control [mode]; a set not known is taken to have the plain three. */
fun modeOnModel(mode: ListeningMode, model: EarbudModel?): Boolean = when (model?.noise ?: EarbudModel.Noise.Basic) {
    EarbudModel.Noise.None -> false
    EarbudModel.Noise.CancelOnly -> mode == ListeningMode.Off || mode == ListeningMode.NoiseCancelling
    EarbudModel.Noise.Basic -> mode != ListeningMode.Adaptive
    EarbudModel.Noise.Adaptive -> true
}

/**
 * The noise control rows, always all four in the same order. Each says why it cannot be chosen:
 * the [model] has no such mode (a set not known is taken to have the plain three), Android [sdk]
 * is too old to open the connection (said before any set connects, as nothing would change it),
 * the feature has no [access], the set is not [connected], the connection is opening or failed,
 * the set is not worn (it changes mode only in the ear), "off" is left out by the set's own
 * setting (changed further down the page where the model takes it), or, on a model with a
 * press-and-hold cycle, the mode is not in it, as the set will not sit in a mode left out of it.
 * The cycle is the one last sent from this phone, or the default, since sets never report it;
 * off is the exception while it is allowed.
 */
fun modeRows(model: EarbudModel?, access: EarbudsAccess, connected: Boolean, link: LinkState, sdk: Int): List<ModeRow> {
    val noise = model?.noise ?: EarbudModel.Noise.Basic
    val headset = model?.form == EarbudModel.Form.Headset
    val open = link as? LinkState.Open
    val cycle = open?.takeIf { model?.settings?.contains(BudSetting.ModeCycle) == true }?.let { known(BudSetting.ModeCycle, it.settings) }
    val shared = if (noise == EarbudModel.Noise.None) {
        "${model?.label ?: "these earbuds"} have no noise control."
    } else {
        linkBlocked(headset, access, connected, link, sdk, needsEar = true)
    }
    return ListeningMode.entries.map { mode ->
        val blocked = shared ?: when {
            !modeOnModel(mode, model) -> "not on these earbuds."
            mode == ListeningMode.Off && open?.allowOff == false -> if (model?.settings?.contains(BudSetting.AllowOff) == true) {
                "left out of the modes. turn on \"off among the modes\" below to choose it."
            } else {
                "left out in the earbuds' own settings."
            }
            mode != ListeningMode.Off && cycle != null && cycle and BudSetting.cycleBit(mode) == 0 ->
                "left out of the press-and-hold modes. add it to them below to choose it."
            else -> null
        }
        ModeRow(mode, modeLabel(mode), current = open?.mode == mode, blocked = blocked)
    }
}

/**
 * Why nothing can be changed over the connection now, or null when it can: the feature has no
 * [access] (said as Android [sdk] words it), the set is not [connected], the connection is opening or failed, or the change
 * [needsEar] and the set (a [headset] or buds) is not worn, as it holds such changes back then.
 * [what] names what cannot be changed: one row, or a whole section said once above its rows.
 */
fun linkBlocked(headset: Boolean, access: EarbudsAccess, connected: Boolean, link: LinkState, sdk: Int, needsEar: Boolean, what: String = "this"): String? {
    val open = link as? LinkState.Open
    return when {
        access != EarbudsAccess.Granted -> accessLine(access, sdk)
        !connected -> "connect the earbuds to change $what."
        link is LinkState.Failed -> failureLine(link.why)
        open == null -> CONNECTING
        needsEar && open.anyInEar == false -> if (headset) "put the headphones on to change $what." else "put an earbud in to change $what."
        else -> null
    }
}

/** The reason while the connection is still opening: the one reason that is a wait. */
const val CONNECTING = "connecting to the earbuds…"

/** Why the connection failed, short enough for the two lines now playing gives a reason. */
fun failureLine(why: LinkFailure): String = when (why) {
    LinkFailure.PhoneCannot -> "this phone's bluetooth refused the connection this needs."
    LinkFailure.NoAnswer -> "the earbuds did not answer. open this page again to retry."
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
 * A kind the [broadcast] carries from the direct connection decides first, as that speaks for the
 * connected set even when every part is out of reach. Else what the broadcast reads decides, when
 * it reads any battery, so a set not known by its model shows the parts it has rather than those
 * of a model remembered from before; else the [model].
 */
fun partLines(model: EarbudModel?, broadcast: Broadcast?): List<PartLine> {
    val budsRead = broadcast != null && (broadcast.left != null || broadcast.right != null || broadcast.case != null)
    val headset = when {
        broadcast?.form != null -> broadcast.form == EarbudModel.Form.Headset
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

/**
 * What the page shows of the set: the [broadcast], with each battery the direct connection reports
 * ([link]) in place of the broadcast's, as the set's own report is to the percent and needs neither
 * its keys nor a broadcast heard. A part the connection says is out of reach shows no reading, even
 * where the broadcast still has one. Whether each bud is worn still comes from the broadcast.
 * The connection speaks for the connected set, so a broadcast of the other kind (a headset's while
 * the connection reports buds, or the reverse) is another set's and is left out entirely: without
 * the set's identity key the broadcast taken may be a neighbour's. With no broadcast, or only
 * another set's, the link's readings stand alone, under the [model] known. The kind the link's
 * parts say is kept on the result, so a set whose every part is out of reach still shows its own
 * parts rather than those of a broadcast or a model remembered from before.
 */
fun withLinkBatteries(broadcast: Broadcast?, model: EarbudModel?, link: LinkState): Broadcast? {
    val read = (link as? LinkState.Open)?.batteries ?: return broadcast
    val named = AapEvent.Batteries.Part.entries.filter { read.of(it) != null || it in read.away }
    val linkHeadset = AapEvent.Batteries.Part.Single in named
    val linkBuds = named.any { it != AapEvent.Batteries.Part.Single }
    // A known model says the broadcast's kind even when it carries no battery; else what it reads does.
    val heard = broadcast?.model?.form
    val otherSet = broadcast != null && (
        (linkBuds && (heard == EarbudModel.Form.Headset || broadcast.headset != null)) ||
            (linkHeadset && (heard == EarbudModel.Form.Buds || broadcast.left != null || broadcast.right != null || broadcast.case != null))
        )
    val base = broadcast?.takeUnless { otherSet } ?: Broadcast(model)
    fun pick(part: AapEvent.Batteries.Part, fallback: Battery?) = if (part in read.away) null else read.of(part) ?: fallback
    return base.copy(
        left = pick(AapEvent.Batteries.Part.Left, base.left),
        right = pick(AapEvent.Batteries.Part.Right, base.right),
        case = pick(AapEvent.Batteries.Part.Case, base.case),
        headset = pick(AapEvent.Batteries.Part.Single, base.headset),
        form = when {
            linkHeadset -> EarbudModel.Form.Headset
            linkBuds -> EarbudModel.Form.Buds
            else -> base.form
        },
    )
}

/** Whether each bud is in the ear, or the headset worn, where the set says. */
fun earLines(broadcast: Broadcast?): List<String> {
    if (broadcast == null) return emptyList()
    broadcast.worn?.let { return listOf(if (it) "being worn" else "not being worn") }
    return listOfNotNull(
        broadcast.leftInEar?.let { inEar(Part.Left, it) },
        broadcast.rightInEar?.let { inEar(Part.Right, it) },
    )
}

private fun inEar(part: Part, inEar: Boolean) = (if (part == Part.Left) "left" else "right") + if (inEar) " in the ear" else " out of the ear"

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
