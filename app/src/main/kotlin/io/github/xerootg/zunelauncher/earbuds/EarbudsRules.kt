package io.github.xerootg.zunelauncher.earbuds

import io.github.xerootg.zunelauncher.earbuds.capod.Broadcast
import io.github.xerootg.zunelauncher.earbuds.capod.EarbudModel

/** How long after a set disconnects it still counts as connected, so its case can be seen as it closes. */
const val LingerMs = 60_000L

/** How old a broadcast may be and still describe the set now. */
const val FreshMs = 10_000L

/** How old the last reading may be when listening starts again before it is dropped rather than shown as now. */
const val StaleMs = 180_000L

/** How long a pause made by a bud coming out waits for it to go back in before it is let go. */
const val ResumeMs = 300_000L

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
 * a supported set counts as connected, and only while the launcher is in front (where the battery
 * is seen) or [pauseWatching]: pause-when-out is on and the launcher's own player is playing, so
 * there is something of its own to pause. Another app's audio alone is never a reason, since
 * nothing would be seen or done. Playback paused because a bud came out ([resumePending]) keeps
 * it listening, to resume when it is back.
 */
fun shouldScan(granted: Boolean, bluetoothOn: Boolean, counted: Boolean, inFront: Boolean, pauseWatching: Boolean, resumePending: Boolean): Boolean =
    granted && bluetoothOn && counted && (inFront || pauseWatching || resumePending)

/**
 * One broadcast as heard: who sent it ([source], the sender's address, held in memory only to
 * tell senders apart), what it said, how strong it was, and when (milliseconds). [heard] lists
 * are in the order heard.
 */
class Heard(val source: String, val broadcast: Broadcast, val rssi: Int, val atMs: Long)

/**
 * The reading that stands for the connected set. Among those heard in the last [FreshMs] and
 * strong enough, those of the [known] model when one is heard, else any, so a model remembered
 * wrongly gives way. The [current] sender is kept while it is still heard among them, so a
 * neighbour's set that is louder for a moment does not take over the figures or the pause;
 * otherwise the strongest is chosen. That sender's newest broadcast is taken, so the reading
 * follows the set at once rather than an older, louder one. Null when none is near.
 */
fun pick(heard: List<Heard>, known: EarbudModel?, current: String?, nowMs: Long): Heard? {
    val near = heard.filter { nowMs - it.atMs in 0..FreshMs && it.rssi >= MinRssi }
    val same = near.filter { known != null && it.broadcast.model == known }
    val pool = same.ifEmpty { near }
    val source = current?.takeIf { kept -> pool.any { it.source == kept } } ?: pool.maxByOrNull { it.rssi }?.source ?: return null
    return pool.last { it.source == source }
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
 * itself is ever resumed, only while nothing else has changed it or started playing, and only within [ResumeMs],
 * so a bud put back much later does not start the music again. A reading counts once it has
 * been heard twice in a row, so a single stray broadcast neither pauses nor resumes. It acts
 * only while the set is actually connected: during the minute a set still counts after it
 * disconnects, the buds being worn again (or another set of the same model nearby) must not
 * start playback through the phone's speaker.
 */
class EarPause {
    private var steady: Set<Part>? = null
    private var candidate: Set<Part>? = null
    private var pausedFor: Set<Part>? = null
    private var pausedAtMs = 0L
    private var wasPlaying = false

    /** Whether this rule paused playback and still waits, at [nowMs], for the bud to go back in. */
    fun resumePending(nowMs: Long): Boolean = pausedFor != null && nowMs - pausedAtMs in 0 until ResumeMs

    /** When a pending resume is let go, or null when none is pending. */
    fun resumeUntilMs(): Long? = pausedFor?.let { pausedAtMs + ResumeMs }

    /**
     * Hears what is in the ear now, [worn] (null when not known), at [nowMs], and says what to
     * do. With the set not [attached] (disconnected, though it still counts) everything is
     * forgotten and nothing is done.
     */
    fun onWorn(worn: Set<Part>?, playing: Boolean, enabled: Boolean, attached: Boolean, nowMs: Long): EarAction {
        if (!enabled || !attached) {
            forget()
            return EarAction.Nothing
        }
        if (pausedFor != null && !resumePending(nowMs)) pausedFor = null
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
                pausedAtMs = nowMs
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

    /** Lets a pending resume go, as when another app starts playing: the set is no longer this rule's to resume. */
    fun letGo() {
        pausedFor = null
    }

    /** Forgets everything, as when the set disconnects or the setting is turned off. */
    fun forget() {
        steady = null
        candidate = null
        pausedFor = null
    }
}
