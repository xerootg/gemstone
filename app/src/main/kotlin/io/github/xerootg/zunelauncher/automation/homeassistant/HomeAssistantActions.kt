package io.github.xerootg.zunelauncher.automation.homeassistant

import io.github.xerootg.zunelauncher.automation.ActionException
import io.github.xerootg.zunelauncher.automation.ActionProvider
import io.github.xerootg.zunelauncher.automation.AutomationAction
import io.github.xerootg.zunelauncher.automation.Failure
import io.github.xerootg.zunelauncher.automation.FireRequest
import io.github.xerootg.zunelauncher.automation.Fired
import io.github.xerootg.zunelauncher.automation.Listing
import io.github.xerootg.zunelauncher.automation.Risk
import io.github.xerootg.zunelauncher.automation.fireLine
import io.github.xerootg.zunelauncher.automation.refusedLine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What a Home Assistant server last said: its scenes and locks, null until it first answers, the
 * line saying why it could not be read last time, if it could not, and when it was last read in
 * full ([readAt], on a monotonic clock in milliseconds). The entities from before a failure are
 * kept, so a row keeps its name; a lock's state from before is not shown while [problem] stands
 * or once it is old (see [lockStale]).
 */
data class HaView internal constructor(val entities: List<HaEntity>?, val problem: String?, val readAt: Long? = null) {
    /** Whether the server has answered at least once. */
    val read: Boolean get() = entities != null
}

/**
 * The scenes and locks of the signed-in Home Assistant server. Everything it learns is held in
 * memory only: [view] for the screens, read again on [refresh], and the state a lock is moving
 * to while an action on it is under way.
 *
 * Before an action is sent its entity is read once, so one that is gone says so instead of
 * being sent into nothing. A lock action, once the server takes it, shows the lock as locking
 * or unlocking and reads the lock again every [stepMillis] until the server reports where it
 * settled, or [followMillis] pass; then the row shows what the server reports.
 */
class HomeAssistantActions internal constructor(
    val accountId: String,
    /** The server's address, which the owner's choice of scenes and locks is kept by. */
    val server: String,
    private val client: HaClient,
    private val stepMillis: Long = 1000L,
    private val followMillis: Long = 30_000L,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) : ActionProvider {
    override val id = HA_PROVIDER

    private val _view = MutableStateFlow(HaView(null, null))
    val view: StateFlow<HaView> = _view

    // The state each lock is shown in while an action on it is under way, by entity id.
    private val pending = MutableStateFlow<Map<String, String>>(emptyMap())

    /** The state each lock with an action under way is shown in, by entity id, for screens to follow. */
    val moving: StateFlow<Map<String, String>> = pending

    /** Reads every scene and lock again. Never throws; a failure is kept in [view]. */
    suspend fun refresh() {
        try {
            val offered = client.states().filter { it.domain == HaDomain.SCENE || it.domain == HaDomain.LOCK }
            _view.value = HaView(offered, null, clock())
        } catch (e: ActionException) {
            _view.update { it.copy(problem = readLine(e)) }
        }
    }

    /**
     * Reads only the locks [entityIds] again, one by one, for the poll while the page is in
     * front: far less than every entity on a large install. A lock the server no longer has
     * drops out of [view]; any other failure is kept as the problem, and a full read of every
     * entity is made instead while none has been read yet.
     */
    suspend fun refreshLocks(entityIds: List<String>) {
        if (_view.value.entities == null) return refresh()
        // Nothing asked is nothing learned: a failure stands, and an old read stays old.
        if (entityIds.isEmpty()) return
        try {
            for (entityId in entityIds) {
                try {
                    keep(client.state(entityId))
                } catch (e: ActionException) {
                    if (e.failure != Failure.Gone) throw e
                    _view.update { view -> view.copy(entities = view.entities?.filter { it.entityId != entityId }) }
                }
            }
            _view.update { it.copy(problem = null, readAt = clock()) }
        } catch (e: ActionException) {
            _view.update { it.copy(problem = readLine(e)) }
        }
    }

    /**
     * The action for [entity], as it stands now. While the latest read failed, or the last good
     * one is old, a lock shows no state at all, only that its state is not known and why, and
     * cannot be used: a state remembered from before is not the door's state now.
     */
    fun actionOf(entity: HaEntity): AutomationAction {
        if (entity.domain == HaDomain.SCENE) return sceneAction(entity)
        val view = _view.value
        val moving = pending.value[entity.entityId]
        // While an action is followed its lock is read every step, so only a failed read hides it.
        val stale = if (moving != null) view.problem else lockStale(view.problem, view.readAt, clock())
        return lockAction(entity, moving, stale)
    }

    /** The entity last read for [entityId], if the server reported it. */
    internal fun entity(entityId: String): HaEntity? = _view.value.entities?.firstOrNull { it.entityId == entityId }

    override suspend fun actions(): Listing {
        refresh()
        val view = _view.value
        val entities = view.entities
        return if (view.problem != null || entities == null) Listing.Failed(view.problem.orEmpty()) else Listing.Listed(entities.map(::actionOf))
    }

    override suspend fun fire(request: FireRequest): Fired {
        val action = request.action
        val entityId = action.key
        val domain = entityId.substringBefore('.')
        val service = when {
            domain == HaDomain.SCENE && action.verb == HaVerb.ACTIVATE -> "turn_on"
            domain == HaDomain.LOCK && action.verb == HaVerb.LOCK -> "lock"
            // Only ever from a confirmation: unlocking is guarded.
            domain == HaDomain.LOCK && action.verb == HaVerb.UNLOCK && action.risk == Risk.Guarded -> "unlock"
            else -> return Fired.Failed(NOT_OFFERED)
        }
        val now = try {
            client.state(entityId)
        } catch (e: ActionException) {
            return Fired.Failed(if (e.failure == Failure.Gone) GONE else readLine(e))
        }
        if (domain == HaDomain.LOCK) {
            keep(now)
            // A lock may have moved since the confirmation opened: what was asked must still be
            // what a tap on it does now, or nothing is sent.
            val fresh = lockAction(now)
            if (fresh.blocked != null) return Fired.Failed("not sent: ${fresh.blocked}")
            if (fresh.verb != action.verb || fresh.needsCode != action.needsCode) return Fired.Failed("not sent: the lock is ${fresh.state} now")
        }
        return try {
            client.call(domain, service, entityId, request.code)
            if (domain == HaDomain.LOCK) pending.update { it + (entityId to lockMoving(action.verb)) }
            Fired.Done(if (domain == HaDomain.LOCK) "sent" else "done")
        } catch (e: ActionException) {
            Fired.Failed(callLine(e, request.code != null))
        }
    }

    /** Reads a lock back until it settles; for anything else, or a failure, reads everything once. */
    override suspend fun afterFire(request: FireRequest, result: Fired) {
        val entityId = request.action.key
        if (result !is Fired.Done || entityId.substringBefore('.') != HaDomain.LOCK) {
            refresh()
            return
        }
        val target = lockTarget(request.action.verb)
        try {
            // The whole follow, reads included, ends after followMillis whatever the reads do.
            withTimeoutOrNull(followMillis) {
                while (true) {
                    delay(stepMillis)
                    val now = try {
                        client.state(entityId)
                    } catch (e: ActionException) {
                        if (e.failure == Failure.Gone) break
                        // Shown at once, so the row says the state is not known; a read that
                        // failed is tried again on the next step.
                        _view.update { it.copy(problem = readLine(e)) }
                        continue
                    }
                    keep(now)
                    _view.update { it.copy(problem = null) }
                    if (now.state == target || now.state == "jammed") break
                }
            }
        } finally {
            pending.update { it - entityId }
            refresh()
        }
    }

    // Puts one entity read on its own into the view, in its place, or at the end if it is back.
    private fun keep(entity: HaEntity) = _view.update { view ->
        val entities = view.entities ?: return@update view
        val replaced = entities.map { if (it.entityId == entity.entityId) entity else it }
        view.copy(entities = if (entities.any { it.entityId == entity.entityId }) replaced else replaced + entity)
    }

    override fun toString() = "HomeAssistantActions($accountId)"

    companion object {
        const val GONE = "no longer on the server"
        const val NOT_OFFERED = "not something this server can do"
        const val READING = "reading…"

        /** How old a lock read may be and still be shown: a little over two polls of the page. */
        const val FRESH_MILLIS = 10_000L

        /**
         * Why a lock's state last read cannot be shown, or null if it can: the read failed
         * ([problem]), or it was never made or is older than [FRESH_MILLIS] at [now]. An old read
         * is not shown while the next one is on its way, which on a page reopened hours later,
         * or a server out of reach, can take until the call times out.
         */
        fun lockStale(problem: String?, readAt: Long?, now: Long): String? = when {
            problem != null -> problem
            readAt == null || now - readAt > FRESH_MILLIS -> READING
            else -> null
        }

        const val WRONG_TOKEN = "the server turned the token down: sign in again in settings, under media sources"

        /** The line for a read that failed. */
        fun readLine(e: ActionException): String = when {
            e.status == 401 || e.status == 403 -> WRONG_TOKEN
            e.failure == Failure.TimedOut -> "the server did not answer in time"
            else -> fireLine(e.failure, e.status)
        }

        // The line for a service call that failed. A refused token is the account's problem, and
        // anything else refused is the call's: with a code sent, most likely the code.
        private fun callLine(e: ActionException, withCode: Boolean): String = when {
            e.status == 401 || e.status == 403 -> WRONG_TOKEN
            e.failure == Failure.Gone -> GONE
            withCode && e.failure == Failure.Refused -> "the code may not be right: " + refusedLine(e.status)
            else -> fireLine(e.failure, e.status)
        }
    }
}
