package io.github.xerootg.gemstone.keep

import io.github.xerootg.gemstone.net.OFFLINE
import io.github.xerootg.gemstone.net.WaitingWrites
import io.github.xerootg.gemstone.net.keptLine
import io.github.xerootg.gemstone.sources.feeds.Blobs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.time.Instant

/**
 * The owner's Google Keep notes and checklists, read with the notes sync and kept on the phone
 * for showing between reads.
 *
 * Reading happens only when asked ([refresh]: the lists page opening, or a pull), never in the
 * background, and picks up from the version last read. Ticking a line shows at once, then reads
 * what changed since the last read and builds the tick from that, so it never carries words or
 * fields that another device has since changed; it is sent once, and if it does not go through it
 * is undone and the lists are read again. A tick is never sent again by itself. Nothing here is
 * logged: the notes are the owner's own words.
 *
 * A tick made while Google cannot be reached (offline, or the read before it fails to connect)
 * has not been sent at all, so it is kept in [waiting], keeps showing, and [sendWaiting] sends it
 * once the network is back, through the same read-then-tick as any tap. It leaves the waiting list
 * as it goes out, so even then it is sent at most once.
 *
 * What is kept ([cache], in storage outside every backup and the settings export) is tied to the
 * account it came from: another account's, or none, is dropped. Signing out drops it too.
 */
class KeepLists(
    private val account: KeepAccount,
    private val api: KeepApi,
    private val cache: Blobs,
    private val online: () -> Boolean,
    private val scope: CoroutineScope,
    private val waiting: WaitingWrites<Boolean>? = null,
    private val clock: () -> Instant = Instant::now,
) {
    /** What the lists page shows: the notes (null until any are known), whether a read is under way, and one line about the last one. */
    data class View(val notes: List<KeepNote>? = null, val reading: Boolean = false, val line: String? = null)

    @Serializable
    private class Kept(val account: String, val version: String? = null, val nodes: List<JsonObject> = emptyList(), val savedAt: Long? = null)

    private val lock = Mutex()

    // Under [lock], except that [forget] replaces them all at once after raising [generation].
    @Volatile private var tree = KeepTree()
    @Volatile private var version: String? = null

    // When what is kept was last brought up to date with Google, for the line shown offline.
    @Volatile private var savedAt: Long? = null
    @Volatile private var loadedFor: String? = null
    @Volatile private var generation = 0

    // Lines ticked or unticked here and not yet saved, shown over what the server last said, each
    // with the tap that set it, so a tap finishing never clears a later tap's state.
    private class Pending(val checked: Boolean, val tap: Long)
    private var ticks: Map<String, Pending> = emptyMap()
    private var taps = 0L

    // Set by a read that could not reach Google, and [offline] when that was for want of the
    // internet rather than Google not answering; both under [lock].
    private var unreached = false
    private var offline = false

    private val _view = MutableStateFlow(View())
    val view: StateFlow<View> = _view

    init {
        account.onSignOut(::forget)
    }

    /** Reads what changed since the last read, in the background of the page that asked. */
    fun refresh() {
        scope.launch { lock.withLock { read() } }
    }

    /** Ticks or unticks the line [itemId]; see the class for what happens when it does not go through. */
    fun setChecked(itemId: String, checked: Boolean) {
        val at = generation
        val tap = synchronized(this) { (++taps).also { ticks = ticks + (itemId to Pending(checked, it)) } }
        publish()
        // Joins the queue for the lock at once, on the tapping thread, so taps go out in the order
        // they were made; the work itself runs off that thread.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            lock.withLock {
                withContext(Dispatchers.IO) {
                    if (at != generation) return@withContext
                    var kept = false
                    try {
                        kept = sendOrKeep(itemId, checked)
                    } finally {
                        if (!kept) synchronized(this@KeepLists) { if (ticks[itemId]?.tap == tap) ticks = ticks - itemId }
                        publish()
                    }
                }
            }
        }
    }

    /**
     * Sends each tick left waiting, once, for when the network is back: each leaves the waiting
     * list before it goes out, and one that fails is undone as any tick is, never kept again.
     */
    fun sendWaiting() {
        val keep = waiting ?: return
        val at = generation
        scope.launch {
            lock.withLock {
                withContext(Dispatchers.IO) {
                    if (runCatching { keep.all() }.getOrDefault(emptyMap()).isEmpty()) return@withContext
                    if (!load() || at != generation) return@withContext
                    val email = loadedFor ?: return@withContext
                    for ((key, checked) in runCatching { keep.all() }.getOrDefault(emptyMap())) {
                        val itemId = key.removePrefix("$email|").takeIf { it != key } ?: continue
                        // Sent only once off the list: one that cannot be taken off stays, unsent.
                        if (runCatching { keep.remove(key, checked) }.isFailure) return@withContext
                        // Still out of reach, nothing was sent: it goes back to wait, and so do the rest.
                        if (!send(itemId, checked)) {
                            if (runCatching { keep.put(key, checked) }.isSuccess) {
                                say(if (offline) WAITING else WAITING_UNREACHABLE)
                            } else {
                                // Storage refusing, it cannot wait any longer: undone, as a failed tick is.
                                synchronized(this@KeepLists) { if (ticks[itemId]?.checked == checked) ticks = ticks - itemId }
                                say(CHANGE_FAILED)
                                publish()
                            }
                            return@withContext
                        }
                        synchronized(this@KeepLists) { if (ticks[itemId]?.checked == checked) ticks = ticks - itemId }
                        publish()
                        if (at != generation) return@withContext
                    }
                }
            }
        }
    }

    // Under [lock]. Sends the tick, or keeps it for later when the read before it could not reach
    // Google, which means nothing was sent; true when kept.
    private suspend fun sendOrKeep(itemId: String, checked: Boolean): Boolean {
        val keep = waiting
        if (keep == null || !load()) {
            send(itemId, checked)
            return false
        }
        val email = loadedFor ?: return false
        // This tap replaces any tick of the line still waiting, which must never go out after it.
        runCatching { keep.remove("$email|$itemId") }
        if (send(itemId, checked)) return false
        if (runCatching { keep.put("$email|$itemId", checked) }.isFailure) return false.also { say(CHANGE_FAILED) }
        say(if (offline) WAITING else WAITING_UNREACHABLE)
        return true
    }

    // Under [lock]. Sends one tick, once, built from what the server holds now: the line may have
    // been changed elsewhere since the page last read, and a tick must never write old words back.
    // False only when the read before it, or the sign-in's renewal, could not reach Google, so
    // nothing was sent.
    private suspend fun send(itemId: String, checked: Boolean): Boolean {
        if (!read()) return !unreached
        // Already as asked (another app changed it meanwhile): nothing to send.
        if (tree.checked(itemId) == checked) return true
        val node = tree.tick(itemId, checked, clock()) ?: return true.also { say(CHANGE_FAILED) }
        val at = generation
        val changes = try {
            api.changes(account.accessToken(), version, listOf(node))
        } catch (e: KeepAccount.Trouble) {
            // A renewal that could not reach Google sent nothing: the tick may wait.
            if (e.line == KeepAccount.OFFLINE) {
                unreached = true
                return false.also { say(e.line) }
            }
            return true.also { say(e.line) }
        } catch (e: KeepApi.Failure) {
            // It may have arrived: what the server holds is read again, never assumed.
            say(CHANGE_FAILED)
            read(keepLine = true)
            return true
        }
        if (at != generation) return true
        // A line the server could not merge, or an answer that no longer follows from the version
        // sent, did not go through as asked: what the server holds is read again, the tick never
        // sent again.
        if (changes.upgradeRecommended) return true.also { say(KeepAccount.NEEDS_UPDATE) }
        if (changes.forceFullResync || changes.nodes.any { (it["mergeConflict"] as? JsonPrimitive)?.booleanOrNull == true }) {
            say(CHANGE_FAILED)
            read(keepLine = true)
            return true
        }
        // The answer brings the line back with its new version; until it does, it stands as sent.
        val echoed = changes.nodes.any { (it["id"] as? JsonPrimitive)?.content == itemId }
        tree = tree.apply(if (echoed) changes.nodes else changes.nodes + node)
        version = changes.toVersion ?: version
        // More to come: the read that fetches it shows its own line when it fails.
        if (changes.truncated) {
            read()
            return true
        }
        save()
        _view.value = _view.value.copy(line = null)
        publish()
        return true
    }

    /**
     * Under [lock]. Reads every change since the last read, page by page, and keeps the result.
     * True when it reached the newest; otherwise the line says why. [keepLine] leaves a line
     * already shown in place when the read works.
     */
    private suspend fun read(keepLine: Boolean = false): Boolean {
        unreached = false
        offline = false
        if (!load()) return false
        if (!online()) return false.also {
            unreached = true
            offline = true
            say(KeepAccount.OFFLINE)
        }
        val at = generation
        _view.value = _view.value.copy(reading = true)
        try {
            var resynced = false
            repeat(MOST_PAGES) {
                val changes = call { token -> api.changes(token, version) } ?: return false
                if (at != generation) return false
                if (changes.forceFullResync) {
                    // Asked to start over again after starting over: what came is not taken as read.
                    if (resynced) return false.also { say(REFUSED) }
                    // The server can no longer say what changed since this version: start over.
                    resynced = true
                    tree = KeepTree()
                    version = null
                    return@repeat
                }
                if (changes.upgradeRecommended) return false.also { say(KeepAccount.NEEDS_UPDATE) }
                tree = tree.apply(changes.nodes)
                version = changes.toVersion ?: version
                if (!changes.truncated) {
                    save()
                    _view.value = View(notes(), line = if (keepLine) _view.value.line else null)
                    return true
                }
            }
            // A server that never stops saying there is more: what came is kept and shown, but the
            // newest is not reached, so nothing is written on top of it until a later read gets there.
            save()
            publish()
            say(UNFINISHED)
            return false
        } finally {
            _view.value = _view.value.copy(reading = false)
        }
    }

    // One read call, with the access token asked for again once if the service turned it down.
    private suspend fun call(make: suspend (String) -> KeepApi.Changes): KeepApi.Changes? = try {
        try {
            make(account.accessToken())
        } catch (e: KeepApi.Failure) {
            if (e.kind != KeepApi.Failure.Kind.Unauthorized) throw e
            make(account.accessToken(renew = true))
        }
    } catch (e: KeepAccount.Trouble) {
        // A renewal that could not reach Google sent nothing either: a tick behind it may wait.
        if (e.line == KeepAccount.OFFLINE) unreached = true
        say(e.line)
        null
    } catch (e: KeepApi.Failure) {
        say(
            when (e.kind) {
                KeepApi.Failure.Kind.Unreachable -> KeepAccount.OFFLINE.also { unreached = true }
                KeepApi.Failure.Kind.Unauthorized -> KeepAccount.SIGN_IN_AGAIN
                KeepApi.Failure.Kind.Refused -> REFUSED
                KeepApi.Failure.Kind.Changed -> KeepAccount.NEEDS_UPDATE
            },
        )
        null
    }

    /**
     * Under [lock]. Brings in what is kept for the signed-in account, once; false while signed
     * out. Kept notes of another account are dropped.
     */
    private suspend fun load(): Boolean {
        account.open()
        val email = account.email() ?: return false.also { say(KeepAccount.SIGNED_OUT) }
        if (loadedFor == email) return true
        val at = generation
        val kept = cache.read(FILE)?.let { text -> runCatching { json.decodeFromString(Kept.serializer(), text) }.getOrNull() }
        // Taken in under the monitor [forget] holds, so a sign-out while the file was being read
        // wins and nothing of the old account comes back.
        val current = synchronized(this) {
            if (at != generation || account.email() != email) return@synchronized false
            if (kept?.account == email) {
                tree = KeepTree().apply(kept.nodes)
                version = kept.version
                savedAt = kept.savedAt
            } else {
                cache.write(FILE, null)
                tree = KeepTree()
                version = null
                savedAt = null
            }
            loadedFor = email
            // Ticks left waiting when the app last closed show again, under any made since.
            waiting?.all()?.forEach { (key, checked) ->
                val itemId = key.removePrefix("$email|").takeIf { it != key } ?: return@forEach
                if (itemId !in ticks) ticks = ticks + (itemId to Pending(checked, ++taps))
            }
            true
        }
        if (!current) return false.also { say(KeepAccount.SIGNED_OUT) }
        publish()
        return true
    }

    /** Shows what is kept on the phone without asking Google anything, for the page as it opens. */
    fun showKept() {
        scope.launch { lock.withLock { load() } }
    }

    // Under [lock]. Kept as the server has it, without changes not yet saved. Written under the
    // same monitor [forget] deletes under, so a save racing a sign-out never brings the file back.
    private fun save() {
        val email = loadedFor ?: return
        val now = clock().toEpochMilli()
        savedAt = now
        val text = json.encodeToString(Kept.serializer(), Kept(email, version, tree.nodes.values.toList(), now))
        synchronized(this) {
            if (loadedFor != email) return
            runCatching { cache.write(FILE, text) }
        }
    }

    // Offline before anything was ever read, there are no lists "as last read" to speak of; with
    // some, the line says how old they are.
    private fun say(line: String) {
        val shown = when {
            line != KeepAccount.OFFLINE -> line
            version == null -> OFFLINE_UNREAD
            else -> savedAt?.let { keptLine(OFFLINE, it, clock().toEpochMilli()) } ?: line
        }
        _view.value = _view.value.copy(line = shown)
    }

    private fun notes(): List<KeepNote>? = if (loadedFor == null) null else tree.notes(synchronized(this) { ticks.mapValues { it.value.checked } })

    private fun publish() {
        _view.value = _view.value.copy(notes = notes())
    }

    // The account went: everything kept for it goes, on the phone and in memory, and any read
    // still under way finds its generation gone and keeps nothing.
    private fun forget() {
        synchronized(this) {
            generation++
            ticks = emptyMap()
            loadedFor = null
            runCatching { cache.write(FILE, null) }
            runCatching { waiting?.clear() }
        }
        tree = KeepTree()
        version = null
        savedAt = null
        _view.value = View()
    }

    companion object {
        /** The kept notes' file, in their own folder outside backups. */
        const val FILE = "notes.json"
        private const val MOST_PAGES = 50

        const val CHANGE_FAILED = "that change did not go through: try it again"
        const val WAITING = "offline: the tick is sent once back online"
        const val WAITING_UNREACHABLE = "google keep unreachable: the tick is sent once it answers"
        const val OFFLINE_UNREAD = "offline"
        const val REFUSED = "google keep answered with an error: try again later"
        const val UNFINISHED = "not every change has been read yet: try again in a moment"

        private val json = Json { ignoreUnknownKeys = true }
    }
}
