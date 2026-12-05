package io.github.xerootg.zunelauncher.automation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * The line a row shows about its latest firing, and whether that firing is still under way.
 * [firing] tells one firing from the next, so clearing an old line never takes a newer one.
 */
data class Feedback(val line: String, val sending: Boolean, val failed: Boolean = false, val firing: Long = 0)

/**
 * Where every firing goes, from the automation page and from home alike. It holds the
 * exactly-once rule in one place: a request goes to its provider's [ActionProvider.fire] once,
 * and while it is under way another request for the same action is turned away rather than
 * queued, so a double tap sends once. Nothing here retries.
 *
 * Firings run in [scope], which outlives the screens, so leaving a page does not cut a request
 * short. Each result shows as [feedback] for [showMillis] from when it came, while the read back
 * goes on beside it, then goes; it is kept in memory only.
 */
class ActionFirer(
    private val scope: CoroutineScope,
    private val showMillis: Long = SHOW_MS,
    private val providers: () -> Collection<ActionProvider>,
) {
    private val inFlight = HashSet<String>()
    private val firings = AtomicLong()
    private val _feedback = MutableStateFlow<Map<String, Feedback>>(emptyMap())

    /** The latest line for each action fired lately, by action id. */
    val feedback: StateFlow<Map<String, Feedback>> = _feedback

    /**
     * Sends [request] once, unless a firing of the same action is still under way. Returns
     * whether it was sent.
     */
    fun fire(request: FireRequest): Boolean {
        val id = request.action.id
        val provider = providers().firstOrNull { it.id == request.action.provider }
        if (provider == null) {
            show(id, Feedback(NO_PROVIDER, sending = false, failed = true))
            return false
        }
        synchronized(inFlight) { if (!inFlight.add(id)) return false }
        val firing = firings.incrementAndGet()
        show(id, Feedback(SENDING, sending = true, firing = firing))
        scope.launch {
            // The result is shown before the action is free again, so a next tap's "sending…"
            // is never overwritten by this firing's result or cleared by its expiry.
            val result = try {
                val result = try {
                    provider.fire(request)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A provider is not meant to throw; if one does, the action may or may not
                    // have gone, and it is not sent again to find out.
                    Fired.Failed(UNKNOWN)
                }
                show(id, Feedback(result.line, sending = false, failed = result is Fired.Failed, firing = firing))
                result
            } finally {
                synchronized(inFlight) { inFlight.remove(id) }
            }
            launch {
                delay(showMillis)
                _feedback.update { if (it[id]?.firing == firing) it - id else it }
            }
            try {
                provider.afterFire(request, result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Only a read back; the result already stands.
            }
        }
        return true
    }

    private fun show(id: String, feedback: Feedback) = _feedback.update { it + (id to feedback) }

    companion object {
        const val SHOW_MS = 4000L
        const val SENDING = "sending…"
        const val NO_PROVIDER = "not available: its server is signed out"
        const val UNKNOWN = "may or may not have arrived: something went wrong"
    }
}
