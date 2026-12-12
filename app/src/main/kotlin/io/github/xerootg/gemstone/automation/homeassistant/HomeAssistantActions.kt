package io.github.xerootg.gemstone.automation.homeassistant

import io.github.xerootg.gemstone.automation.ActionException
import io.github.xerootg.gemstone.automation.ActionProvider
import io.github.xerootg.gemstone.automation.AutomationAction
import io.github.xerootg.gemstone.automation.Deadline
import io.github.xerootg.gemstone.automation.Failure
import io.github.xerootg.gemstone.automation.FireRequest
import io.github.xerootg.gemstone.automation.Fired
import io.github.xerootg.gemstone.automation.Listing
import io.github.xerootg.gemstone.automation.NO_NETWORK
import io.github.xerootg.gemstone.automation.Risk
import io.github.xerootg.gemstone.automation.fireLine
import io.github.xerootg.gemstone.automation.refusedLine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong

/**
 * What a Home Assistant server last said: its scenes and locks, null until it first answers (or
 * a copy kept from before is there), the line saying why it could not be read last time, if it
 * could not, and when it was last read in full ([readAt], wall clock in milliseconds). The
 * entities from before a failure are kept, so a row keeps its name and its last known state; a
 * lock's state from before is marked as last known, with its age, while [problem] stands or once
 * it is old (see [lastKnown]).
 */
data class HaView internal constructor(val entities: List<HaEntity>?, val problem: String?, val readAt: Long? = null) {
    /** Whether the server has answered at least once, now or before the launcher last started. */
    val read: Boolean get() = entities != null
}

/**
 * The scenes and locks of the signed-in Home Assistant server: [view] for the screens, read again
 * on [refresh], and the state a lock is moving to while an action on it is under way. The last
 * full read is kept in [cache] as well, and [view] starts from it, so the page shows its rows at
 * once, network or not.
 *
 * Before an action is sent its entity is read once, so one that is gone, or a lock that has moved
 * since its row was drawn, says so instead of being sent; this is also what makes acting on a
 * last known state safe. Then the address Home Assistant answers at is found (see [HaRouter]),
 * and the action is sent there once; when none answers, it is not sent. The read, the check and
 * the call share one [Deadline], so an action ends in a result within it. The rows change only on
 * what Home Assistant itself answered: an error from anything else at one of its addresses (some
 * other device at the home address, a proxy in front of the outside one) is only a failed read,
 * which keeps the rows as they were. A lock action, once the server takes it, shows the
 * lock as locking or unlocking and reads the lock again every [stepMillis] until the server
 * reports where it settled, or [followMillis] pass; then the row shows what the server reports.
 */
class HomeAssistantActions internal constructor(
    val accountId: String,
    /** The server's address, which the owner's choice of scenes and locks is kept by. */
    val server: String,
    private val client: HaClient,
    private val stepMillis: Long = 1000L,
    private val followMillis: Long = 30_000L,
    private val clock: () -> Long = System::currentTimeMillis,
    private val cache: HaCache? = null,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ActionProvider {
    override val id = HA_PROVIDER

    private val _view = MutableStateFlow(cache?.load().let { HaView(it?.entities, null, it?.at) })
    val view: StateFlow<HaView> = _view

    /** Which address answered last, and on which networks, for settings to say. */
    val lastWay: StateFlow<LastWay?> get() = client.route.lastWay

    // What was last written to the cache, so an unchanged list is not written every poll.
    private var saved: Pair<List<HaEntity>, Long>? = null

    // Full reads by number, so overlapping ones are written in the order they were read.
    private val fullReads = AtomicLong()
    private var savedRead = 0L
    private val saving = Mutex()

    // The state each lock is shown in while an action on it is under way, by entity id.
    private val pending = MutableStateFlow<Map<String, String>>(emptyMap())

    /** The state each lock with an action under way is shown in, by entity id, for screens to follow. */
    val moving: StateFlow<Map<String, String>> = pending

    /** Stops keeping copies, once this server is replaced or signed out; see [HaCache.retire]. */
    internal fun retire() {
        cache?.retire()
    }

    /** Reads every scene and lock again. Never throws; a failure is kept in [view]. */
    suspend fun refresh() {
        try {
            val offered = client.states().filter { it.domain == HaDomain.SCENE || it.domain == HaDomain.LOCK }
            val view = HaView(offered, null, clock())
            _view.value = view
            keepCopy(view, fullReads.incrementAndGet())
        } catch (e: ActionException) {
            _view.update { it.copy(problem = readLine(e)) }
        }
    }

    /**
     * Reads only the locks [entityIds] again, one by one, for the poll while the page is in
     * front: far less than every entity on a large install. A lock Home Assistant itself says it
     * no longer has drops out of [view]; any other failure is kept as the problem, and a full read of every
     * entity is made instead while none has been read yet.
     */
    // Where in the list of locks the next poll starts.
    private var pollFrom = 0

    suspend fun refreshLocks(entityIds: List<String>) {
        if (_view.value.entities == null) return refresh()
        // Nothing asked is nothing learned: a failure stands, and an old read stays old.
        if (entityIds.isEmpty()) return
        // One limit for the whole poll, however many locks it reads.
        val deadline = Deadline(HaClient.READ_MS, client.time)
        // A poll cut short starts the next one where it stopped, so a lock late in the list is
        // read in its turn rather than never.
        val start = pollFrom % entityIds.size
        val order = entityIds.drop(start) + entityIds.take(start)
        try {
            for ((i, entityId) in order.withIndex()) {
                try {
                    keep(client.state(entityId, deadline))
                } catch (e: ActionException) {
                    if (e.failure != Failure.Gone) {
                        // Cut off by time after other reads: that lock is read first next time.
                        // A failure of its own, or a lock that had the whole time to itself, and
                        // the next poll starts after it.
                        val cutOff = e.failure == Failure.TimedOut && i > 0
                        pollFrom = (start + i + if (cutOff) 0 else 1) % entityIds.size
                        throw e
                    }
                    _view.update { view -> view.copy(entities = view.entities?.filter { it.entityId != entityId }) }
                }
            }
            _view.update { it.copy(problem = null, readAt = clock()) }
            // Not kept: only some locks were read, and the copy keeps one age for every entity,
            // so only a full read is written there.
        } catch (e: ActionException) {
            _view.update { it.copy(problem = readLine(e)) }
        }
    }

    // Writes full read number [read], [view], to the cache when what it holds changed, or now and
    // then so its age stays close; off the main thread (on [io]), where the screens' reads end.
    // One write at a time, and never one older than the last written.
    private suspend fun keepCopy(view: HaView, read: Long) {
        val cache = cache ?: return
        val entities = view.entities ?: return
        val at = view.readAt ?: return
        saving.withLock {
            if (read < savedRead) return
            // Every newer read moves the mark, written or not, so no older one can follow it.
            savedRead = read
            val before = saved
            if (before != null && before.first == entities && at - before.second < SAVE_EVERY_MS) return
            saved = entities to at
            withContext(io) { cache.save(entities, at) }
        }
    }

    /**
     * The action for [entity], as it stands now. While the latest read failed, or the last good
     * one is old, a lock shows the state last read marked as last known, with how long ago, and
     * can still be used: the action reads the lock before it is sent and goes only if the lock is
     * still where the row said.
     */
    fun actionOf(entity: HaEntity): AutomationAction {
        if (entity.domain == HaDomain.SCENE) return sceneAction(entity)
        val view = _view.value
        val moving = pending.value[entity.entityId]
        // While an action is followed its lock is read every step, so only a failed read marks it.
        val note = if (moving != null && view.problem == null) null else lastKnown(view.problem, view.readAt, clock())
        return lockAction(entity, moving, note)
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
        val deadline = Deadline(HaClient.SEND_MS, client.time)
        val now = try {
            // The read may take only part of the time, so the call itself always has some left.
            client.state(entityId, deadline.part(PRE_READ_MS))
        } catch (e: ActionException) {
            return Fired.Failed(notSent(e))
        }
        if (domain == HaDomain.LOCK) {
            keep(now)
            // A lock may have moved since the confirmation opened: what was asked must still be
            // what a tap on it does now, or nothing is sent.
            val fresh = lockAction(now)
            if (fresh.blocked != null) return Fired.Failed("not sent: ${fresh.blocked}")
            if (fresh.verb != action.verb || fresh.needsCode != action.needsCode) return Fired.Failed("not sent: the lock is ${fresh.state} now")
        }
        // Which address Home Assistant answers at right now: the action goes there, once, and
        // nowhere at all when none answers.
        val to = try {
            client.reach(deadline.part(REACH_MS))
        } catch (e: ActionException) {
            return Fired.Failed(notSent(e))
        }
        return try {
            client.call(to, domain, service, entityId, request.code, deadline)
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

        /** How old a lock read may be and still be shown as the state now: a little over two polls of the page. */
        const val FRESH_MILLIS = 10_000L

        /** The most of an action's time the read before it may take. */
        const val PRE_READ_MS = 3000L

        /** The most of an action's time finding which address answers may take, so the call keeps at least 2.5 s. */
        const val REACH_MS = 2000L

        // How often an unchanged list is written to the cache again, to keep its age close.
        private const val SAVE_EVERY_MS = 60_000L

        /**
         * How a lock's state last read is marked, or null when it is the state now: it is last
         * known when the latest read failed ([problem]), or the last good one ([readAt]) is
         * older than [FRESH_MILLIS] at [now], with how long ago it was read in words.
         */
        fun lastKnown(problem: String?, readAt: Long?, now: Long): String? = when {
            readAt == null -> "not read yet"
            problem == null && now - readAt in 0..FRESH_MILLIS -> null
            else -> "last known " + agoWords(now - readAt)
        }

        /** How long ago in words, roughly: the rows say an age at a glance, not to the second. */
        fun agoWords(millis: Long): String {
            val minutes = millis / 60_000
            return when {
                minutes < 1 -> "just now"
                minutes < 60 -> "$minutes min ago"
                minutes < 48 * 60 -> "${minutes / 60} h ago"
                else -> "${minutes / (24 * 60)} days ago"
            }
        }

        const val WRONG_TOKEN = "the server turned the token down: sign in again in settings, under media sources"

        // The line for an action stopped before it was sent: said first, so a row cut short still
        // says nothing went.
        private fun notSent(e: ActionException): String = when (e.failure) {
            Failure.Gone -> GONE
            Failure.NoNetwork -> NO_NETWORK
            else -> "not sent: " + readLine(e)
        }

        /** The line for a read that failed. */
        fun readLine(e: ActionException): String = when {
            e.status == 401 || e.status == 403 -> WRONG_TOKEN
            e.failure == Failure.TimedOut -> "the server did not answer in time"
            // A read stands over rows still shown from before, so it says that rather than "not tried".
            e.failure == Failure.NoNetwork -> NO_NETWORK_READ
            else -> fireLine(e.failure, e.status)
        }

        /** The page's line while the phone has no network: the rows are what was read last. */
        const val NO_NETWORK_READ = "no network: showing what was last read"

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
