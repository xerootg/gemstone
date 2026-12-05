package io.github.xerootg.zunelauncher.earbuds

import io.github.xerootg.zunelauncher.earbuds.capod.Broadcast
import io.github.xerootg.zunelauncher.earbuds.capod.EarbudModel

/** How long after a set disconnects it still counts as connected, so its case can be seen as it closes. */
const val LingerMs = 60_000L

/** How old a broadcast may be and still describe the set now. */
const val FreshMs = 10_000L

/**
 * The weakest signal taken for the connected set. Without the set's own key a broadcast cannot
 * be tied to it, so the strongest nearby is taken, and one this faint is someone else's.
 */
const val MinRssi = -85

/** Whether a supported set counts as connected: it is, or it was within the last [LingerMs]. */
fun counted(connected: Boolean, lastConnectedMs: Long?, nowMs: Long): Boolean =
    connected || (lastConnectedMs != null && nowMs - lastConnectedMs in 0 until LingerMs)

/**
 * Whether to listen for broadcasts at all: only with the permissions and Bluetooth on, only while
 * a supported set counts as connected, and only while the launcher is in front or audio plays,
 * since nobody sees the battery otherwise and nothing playing has anything to pause. Playback
 * paused because a bud came out ([resumePending]) keeps it listening, to resume when it is back.
 */
fun shouldScan(granted: Boolean, bluetoothOn: Boolean, counted: Boolean, inFront: Boolean, audioPlaying: Boolean, resumePending: Boolean): Boolean =
    granted && bluetoothOn && counted && (inFront || audioPlaying || resumePending)

/** One broadcast as heard: what it said, how strong it was, and when (milliseconds). */
class Heard(val broadcast: Broadcast, val rssi: Int, val atMs: Long)

/**
 * The broadcast that stands for the connected set: among those heard in the last [FreshMs] and
 * strong enough, the strongest of the [known] model when one is heard, else the strongest of
 * any, so a model remembered wrongly gives way. Null when none is near.
 */
fun pick(heard: List<Heard>, known: EarbudModel?, nowMs: Long): Broadcast? {
    val near = heard.filter { nowMs - it.atMs in 0..FreshMs && it.rssi >= MinRssi }
    val same = near.filter { known != null && it.broadcast.model == known }
    return same.ifEmpty { near }.maxByOrNull { it.rssi }?.broadcast
}

/**
 * [next] with the case's last reading kept from [previous] when [next] has none: a bud sends the
 * case's battery only while it is in the case, so a bud in the ear would otherwise blank it.
 */
fun keepCase(previous: Broadcast?, next: Broadcast): Broadcast =
    if (next.case == null && previous?.case != null && previous.model == next.model) next.copy(case = previous.case) else next

/** The parts that are in the ear, or null when the broadcast does not say. */
fun worn(broadcast: Broadcast): Set<Part>? = when {
    broadcast.worn != null -> if (broadcast.worn) setOf(Part.Headset) else emptySet()
    broadcast.leftInEar != null && broadcast.rightInEar != null ->
        setOfNotNull(Part.Left.takeIf { broadcast.leftInEar }, Part.Right.takeIf { broadcast.rightInEar })
    else -> null
}

/** The parts of a set that have a battery and can be worn. */
enum class Part { Left, Right, Case, Headset }

/** What to do with the launcher's own playback when the earbuds go in or out. */
enum class EarAction { Nothing, Pause, Resume }

/**
 * Pause when a bud comes out of the ear, resume when it is back: only what this rule paused
 * itself is ever resumed, and only while nothing else has changed it. A reading counts once it
 * has been heard twice in a row, so a single stray broadcast neither pauses nor resumes.
 */
class EarPause {
    private var steady: Set<Part>? = null
    private var candidate: Set<Part>? = null
    private var pausedFor: Set<Part>? = null
    private var wasPlaying = false

    /** Whether this rule paused playback and waits for the bud to go back in. */
    val resumePending: Boolean get() = pausedFor != null

    /** Hears what is in the ear now, [worn] (null when not known), and says what to do. */
    fun onWorn(worn: Set<Part>?, playing: Boolean, enabled: Boolean): EarAction {
        if (!enabled) {
            forget()
            return EarAction.Nothing
        }
        if (worn == null) return EarAction.Nothing
        if (worn != candidate) {
            candidate = worn
            return EarAction.Nothing
        }
        val before = steady
        steady = worn
        if (before == null || before == worn) return EarAction.Nothing
        val paused = pausedFor
        return when {
            paused != null && worn.containsAll(paused) -> {
                pausedFor = null
                if (playing) EarAction.Nothing else EarAction.Resume
            }
            paused == null && playing && !worn.containsAll(before) -> {
                pausedFor = before
                EarAction.Pause
            }
            else -> EarAction.Nothing
        }
    }

    /**
     * Hears whether the launcher's playback plays. Starting to play by any other means (the
     * owner, the system's controls) means it is no longer this rule's to resume.
     */
    fun onPlaying(playing: Boolean) {
        if (playing && !wasPlaying) pausedFor = null
        wasPlaying = playing
    }

    /** Forgets everything, as when the set disconnects or the setting is turned off. */
    fun forget() {
        steady = null
        candidate = null
        pausedFor = null
    }
}
