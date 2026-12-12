package io.github.xerootg.gemstone.todo.vikunja

import io.github.xerootg.gemstone.net.OFFLINE
import io.github.xerootg.gemstone.net.UNREACHABLE
import io.github.xerootg.gemstone.net.WaitingWrites
import io.github.xerootg.gemstone.net.keptLine
import io.github.xerootg.gemstone.sources.feeds.Blobs
import io.github.xerootg.gemstone.todo.TodoItem
import io.github.xerootg.gemstone.todo.TodoList
import io.github.xerootg.gemstone.todo.TodoSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.completeWith
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.time.Instant
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The tasks last read, as kept on the phone: the server and user they were read for, and the open tasks by project. */
@Serializable
private data class Kept(
    val server: String,
    val lists: List<TodoList>,
    val projects: List<VikunjaProject> = emptyList(),
    val defaultProject: Long = 0,
    val user: Long = 0,
    val savedAt: Long? = null,
)

/** A tick on its way to the server: [item] as the tap left it. Told apart from an equal tick made later by being a different object. */
private class Tick(val item: TodoItem)

/**
 * A change that could not reach the server and waits on the phone to be sent: a tick ([item] as
 * the tap left it), or a new task ([add]; [item] then stands for it until the server lists it,
 * [project] where it goes, 0 for the default one, and [due] the due date it was given). Kept for
 * one account only, its server and user being its [owner].
 */
@Serializable
data class Held(
    val owner: String,
    val item: TodoItem,
    val add: Boolean = false,
    val project: Long = 0,
    val due: String? = null,
)

/** A change the server took since the latest read began: a tick, or a task [added]. */
private class Taken(val item: TodoItem, val added: Boolean)

/**
 * Everything the to-do knows for one account, as one value that is only ever replaced whole.
 * [server] is the lists as the server last had them, changes it took included; [pending] the
 * ticks on their way, in the order made; [held] the changes waiting on the phone for the network,
 * by their key there; [taken] the changes it took since the latest read began,
 * which that read may have missed. What the pages show is worked out from it by [shown].
 */
private data class Model(
    val loaded: Boolean,
    val server: List<TodoList> = emptyList(),
    val projects: List<VikunjaProject> = emptyList(),
    val defaultProject: Long? = null,
    val pending: List<Tick> = emptyList(),
    val held: List<Pair<String, Held>> = emptyList(),
    val taken: List<Taken> = emptyList(),
    val readAt: Long = Long.MIN_VALUE / 2,
    val savedAt: Long? = null,
    val reading: Boolean = false,
    val line: String? = null,
)

/** The lists as the pages show them: as the server last had them, with the changes waiting and then the ticks on their way laid over in the order made. */
private fun shown(model: Model): List<TodoList> {
    val waiting = model.held.fold(model.server) { all, (_, held) ->
        VikunjaTodo.place(if (held.add) VikunjaTodo.withListOf(all, held.item) else all, held.item)
    }
    return model.pending.fold(waiting) { all, tick -> VikunjaTodo.place(all, tick.item) }
}

/** [lists] with the changes in [taken] made again over them, in the order the server took them. */
private fun withTaken(lists: List<TodoList>, taken: List<Taken>): List<TodoList> = taken.fold(lists) { all, change ->
    VikunjaTodo.place(if (change.added) VikunjaTodo.withListOf(all, change.item) else all, change.item)
}

/** The session that asked has ended: an account change, not a failure. */
private class Ended : CancellationException("the vikunja account changed")

/**
 * The owner's Vikunja as the calendar's to-do: every project that is not archived as a list of its
 * open tasks. Tasks are read only when [refresh] is asked, by a page showing them, and kept in
 * [cache] (outside backups and the settings export) so pages show the last ones at once; the
 * cache goes with a sign-out. A tick shows at once and is undone if the server does not take it.
 * What tasks say is never logged.
 *
 * Everything that changes runs one step at a time, in the order asked, in one session per account:
 * reads, ticks, new tasks, the cache read and written, and what the pages show. A session owns
 * the [Model] and is its only writer; the pages only read the snapshot it publishes after each
 * step. Calls to the server run outside its steps, in two lanes of their own (reads, and changes,
 * each one call after another in the order asked), and what they bring comes back as a step of
 * the session that made them. Signing in or out ends the session and starts a new one before the
 * new account can be used, so nothing begun under one account is sent, shown or kept under the
 * next. The key store, the stored account and the cache are only touched off the main thread:
 * the kept tasks are read by the first [refresh], not when the app starts.
 *
 * A tick or a new task that could not reach the server, and certainly never left the phone, is
 * not lost: it is kept in [waiting], shows as made, and [sendWaiting] sends it once the network is
 * back. Each leaves the waiting list as it goes out, so it is sent at most once: one whose answer
 * never came back is not sent again, and says so. New tasks keep the due date they were given.
 */
class VikunjaTodo internal constructor(
    private val account: VikunjaAccount,
    private val calls: Calls,
    private val cache: Blobs,
    private val clock: () -> Long,
    private val zone: () -> ZoneId,
    private val dispatcher: CoroutineDispatcher,
    private val waiting: WaitingWrites<Held>? = null,
) : TodoSource {
    constructor(
        account: VikunjaAccount,
        api: VikunjaApi,
        tokens: VikunjaTokens,
        cache: Blobs,
        clock: () -> Long,
        zone: () -> ZoneId = ZoneId::systemDefault,
        waiting: WaitingWrites<Held>? = null,
    ) : this(account, ApiCalls(api, tokens), cache, clock, zone, Dispatchers.IO, waiting)

    /**
     * The calls the to-do makes. [guard] throws once the session that asked has ended; each call
     * runs it after it has a JWT and before it sends, so a sign-in to another account meanwhile
     * never gets a call meant for this one.
     */
    internal interface Calls {
        suspend fun user(guard: () -> Unit): VikunjaUser
        suspend fun projects(guard: () -> Unit): List<VikunjaProject>
        suspend fun openTasks(guard: () -> Unit): List<VikunjaTask>
        suspend fun task(guard: () -> Unit, id: Long): JsonObject
        suspend fun update(guard: () -> Unit, id: Long, task: JsonObject)
        suspend fun create(guard: () -> Unit, project: Long, body: JsonObject): VikunjaTask
    }

    override val name = "vikunja"

    private val _lists = MutableStateFlow(emptyList<TodoList>())
    override val lists: StateFlow<List<TodoList>> = _lists

    private val _line = MutableStateFlow<String?>(null)
    override val line: StateFlow<String?> = _line

    private val _reading = MutableStateFlow(false)
    override val reading: StateFlow<Boolean> = _reading

    private val _projects = MutableStateFlow(emptyList<VikunjaProject>())

    /** The projects that are not archived, for choosing where new tasks go. */
    val projects: StateFlow<List<VikunjaProject>> = _projects

    private val _defaultProject = MutableStateFlow<Long?>(null)

    /** The owner's default project in Vikunja: 0 when none is set, null until it has been read. */
    val defaultProject: StateFlow<Long?> = _defaultProject

    private val _addBlocked = MutableStateFlow(blockedLine(Model(loaded = false)))
    override val addBlocked: StateFlow<String?> = _addBlocked

    // One account change at a time; the session in use is only ever swapped under it.
    private val switching = Mutex()

    @Volatile
    private var session = Session(fresh = false)

    override suspend fun refresh(manual: Boolean) = within(Unit) { queue(reads) { read(manual) } }

    override suspend fun setChecked(item: TodoItem, checked: Boolean) = within(Unit) {
        val id = item.id.toLongOrNull()
        if (id == null) {
            // A new task still waiting on the phone has no id on the server to tick yet: the line says so.
            if (item.id.startsWith(WAITING_ITEM)) ask { change { it.copy(line = NOT_SENT_YET) } }
            return@within
        }
        val tick = Tick(item.copy(checked = checked))
        // Shown and handed to the change lane in one step, so the lane sends ticks in the order shown.
        // A tick of the same task still waiting is replaced by this one.
        ask {
            val key = "tick:$id"
            if (model.held.any { it.first == key }) {
                try {
                    waiting?.remove(key)
                } catch (e: Exception) {
                    // The newer tick is sent after it either way, and the last one stands.
                }
                change { it.copy(held = it.held.filter { (k, _) -> k != key }) }
            }
            change { it.copy(pending = it.pending + tick) }
            enqueue(writes) { send(tick, id, checked) }
        }.await()
    }

    override suspend fun add(text: String, dueToday: Boolean): String? {
        val title = text.trim()
        if (title.isEmpty()) return "type what to do first"
        return within("could not add it: " + lineOf(VikunjaException(VikunjaException.Kind.SignedOut))) {
            ask<Deferred<String?>> {
                val blocked = blockedLine(model)
                if (blocked != null) CompletableDeferred(blocked) else enqueue(writes) { create(title, dueToday) }
            }.await()
        }
    }

    override fun pageOf(item: TodoItem): String? =
        account.addresses()?.second?.toHttpUrlOrNull()?.newBuilder()?.addPathSegment("tasks")?.addPathSegment(item.id)?.build()?.toString()

    /**
     * Ends the session in use, runs [change] (the account saved, or forgotten), then puts a new,
     * empty session in its place, with the cache gone. Nothing of the old session runs once this
     * has begun, and the new account is only used by the new session. Seen through to its end.
     */
    internal suspend fun <T> replace(change: suspend () -> T): T = withContext(NonCancellable) {
        switching.withLock {
            session.close()
            val next = Session(fresh = true)
            next.ask { next.start() }
            try {
                change()
            } finally {
                session = next
                next.ask { next.republish() }
            }
        }
    }

    /** Drops everything read: the account is gone or another has come. */
    internal suspend fun clear() = replace {}

    /**
     * Sends every change left waiting, in the order made, for when the network is back; the kept
     * tasks and changes are read first if nothing has read them yet.
     */
    suspend fun sendWaiting() = within(Unit) {
        // Nothing waiting, nothing is read: the kept tasks still wait for the first refresh.
        val keep = waiting ?: return@within
        if (withContext(dispatcher) { runCatching { keep.all() }.getOrDefault(emptyMap()) }.isEmpty()) return@within
        ask { load() }
        queue(writes) { sendHeld() }
    }

    /** Lets every change waiting go, with the account they were made under. */
    internal fun dropWaiting() {
        try {
            waiting?.clear()
        } catch (e: Exception) {
            // Kept for an owner no longer signed in, they are never shown or sent.
        }
    }

    /** Says again why adding cannot be done, after the account changed. */
    suspend fun accountChanged() = within(Unit) { ask { republish() } }

    /** Waits until every read and change asked so far has finished, shown and kept. */
    internal suspend fun idle() = within(Unit) {
        queue(reads) {}
        queue(writes) {}
    }

    // Runs [work] in the session in use; once that session has ended, it gives [ended] instead.
    private suspend fun <T> within(ended: T, work: suspend Session.() -> T): T {
        val here = session
        return try {
            here.work()
        } catch (e: CancellationException) {
            if (!here.open && currentCoroutineContext().isActive) ended else throw e
        }
    }

    /** One account's to-do: the only place its [Model] is read or changed. */
    private inner class Session(fresh: Boolean) {
        private val job = SupervisorJob()
        private val scope = CoroutineScope(job + dispatcher)
        private val steps = Channel<() -> Unit>(Channel.UNLIMITED)
        val reads = Channel<suspend () -> Unit>(Channel.UNLIMITED)
        val writes = Channel<suspend () -> Unit>(Channel.UNLIMITED)

        @Volatile
        var open = true
            private set

        // Only ever touched by a step.
        var model = Model(loaded = fresh)
            private set

        private val actor = scope.launch {
            for (step in steps) {
                if (!isActive) break
                step()
            }
        }

        init {
            scope.launch { for (work in reads) work() }
            scope.launch { for (work in writes) work() }
        }

        /** Runs [step] in its turn and gives back what it gave. Throws [Ended] once the session has ended. */
        suspend fun <T> ask(step: () -> T): T {
            val answer = CompletableDeferred<T>(job)
            if (!open || steps.trySend { answer.completeWith(runCatching(step)) }.isFailure) throw Ended()
            return answer.await()
        }

        /** Hands [work] to [lane], after everything handed to it before; what it gives can be waited for. */
        fun <T> enqueue(lane: Channel<suspend () -> Unit>, work: suspend () -> T): Deferred<T> {
            val answer = CompletableDeferred<T>(job)
            if (!open || lane.trySend { answer.completeWith(runCatching { work() }) }.isFailure) answer.cancel(Ended())
            return answer
        }

        suspend fun <T> queue(lane: Channel<suspend () -> Unit>, work: suspend () -> T): T = enqueue(lane, work).await()

        fun guard() {
            if (!open) throw VikunjaException(VikunjaException.Kind.SignedOut)
        }

        /** Ends the session: no step runs once this returns, calls on their way are cancelled, and what they bring is dropped. */
        suspend fun close() {
            open = false
            job.cancel()
            actor.join()
        }

        /** A new account's first step: nothing shown, and nothing kept from the one before. */
        fun start() {
            write(null)
            publish()
        }

        fun republish() = publish()

        fun change(next: (Model) -> Model) {
            model = next(model)
            publish()
        }

        private fun publish() {
            val now = model
            _lists.value = shown(now)
            _projects.value = now.projects
            _defaultProject.value = now.defaultProject
            _line.value = now.line
            _reading.value = now.reading
            _addBlocked.value = blockedLine(now)
        }

        // A read, in the read lane. The kept tasks first, the first time; then the server, unless
        // a read finished moments ago and the owner did not ask.
        suspend fun read(manual: Boolean) {
            val go = ask {
                load()
                if (!manual && clock() - model.readAt < FRESH_MS) {
                    false
                } else {
                    // What the server took so far is already in [Model.server]; this read collects anew.
                    change { it.copy(reading = true, taken = emptyList()) }
                    true
                }
            }
            if (!go) return
            val read = try {
                val user = calls.user(::guard)
                val projects = calls.projects(::guard).filter { !it.archived }
                Result.success(Triple(user, projects, calls.openTasks(::guard)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            ask {
                read.onSuccess { (user, projects, tasks) ->
                    change {
                        it.copy(
                            server = withTaken(listsOf(projects, tasks), it.taken),
                            projects = projects,
                            defaultProject = user.settings.defaultProject,
                            taken = emptyList(),
                            readAt = clock(),
                            savedAt = clock(),
                            reading = false,
                            line = null,
                        )
                    }
                    keep()
                    // The server answering is the moment for what waited for it, whatever the
                    // phone's network did meanwhile.
                    if (model.held.isNotEmpty()) enqueue(writes) { sendHeld() }
                }.onFailure { e ->
                    val failed = e as? VikunjaException
                    val line = if (failed?.kind == VikunjaException.Kind.Offline) {
                        keptLine(if (failed.noNetwork) OFFLINE else UNREACHABLE, model.savedAt, clock())
                    } else {
                        lineOf(e)
                    }
                    change { it.copy(reading = false, line = line) }
                }
            }
        }

        // A tick, in the change lane: the whole task as the server has it, sent back with done
        // changed. Taken, it becomes part of what the server has; refused, it goes, and the task
        // shows as the server last had it (or as a later tick of it still on its way).
        suspend fun send(tick: Tick, id: Long, checked: Boolean) {
            // Failing before the update, nothing was changed; failing in it, only if it never left.
            var notSent = true
            val failed = try {
                val task = calls.task(::guard, id)
                notSent = false
                calls.update(::guard, id, JsonObject(task + ("done" to JsonPrimitive(checked))))
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e
            }
            ask {
                if (failed == null) {
                    change { it.copy(server = place(it.server, tick.item), pending = it.pending - tick, taken = it.taken + Taken(tick.item, false), line = null) }
                    keep()
                } else if (unreached(failed, notSent) && hold("tick:$id", tick.item, add = false, offline = (failed as VikunjaException).noNetwork)) {
                    change { it.copy(pending = it.pending - tick) }
                } else {
                    change { it.copy(pending = it.pending - tick, line = (if (checked) "could not mark it done" else "could not mark it not done") + ": " + lineOf(failed)) }
                }
            }
        }

        // A new task, in the change lane. Before anything was read the default project is not
        // known yet: it is asked for now. One that waited on the phone comes with the [project]
        // and [due] date it was given, and under its [key] there, kept again if it still cannot go.
        // One that waited and is now [again] turned down without the server making anything (the
        // sign-in refused, say) is kept waiting too, so the title typed is never lost.
        suspend fun create(title: String, dueToday: Boolean, project: Long = 0, due: String? = null, key: String? = null, again: Held? = null): String? {
            val dueDate = due ?: if (dueToday) endOfToday() else null
            var notSent = true
            return try {
                createNow(title, project, dueDate) { notSent = false }
            } catch (e: VikunjaException) {
                val holding = key ?: "add:${clock()}-${(++adds)}"
                when {
                    unreached(e, notSent) && ask { holdAdd(holding, title, project, dueDate, e.noNetwork) } -> null
                    again != null && nothingMade(e, notSent) && ask { holdAgain(holding, again, e) } -> null
                    again != null -> "could not add “$title”: " + lineOf(e)
                    else -> "could not add it: " + lineOf(e)
                }
            }
        }

        // Whether [e] certainly left nothing on the server: refused before it went, the sign-in
        // turned down, or a request the server answered as wrong, which makes nothing.
        private fun nothingMade(e: VikunjaException, notSent: Boolean): Boolean =
            notSent || e.notSent || e.kind == VikunjaException.Kind.SignedOut || e.status in 400..499

        // A step. Puts [held] back on the waiting list as it was, under the account it was made
        // under even while signed out, the line naming it and why it did not go; false when
        // storage refuses.
        private fun holdAgain(key: String, held: Held, e: VikunjaException): Boolean {
            val keep = waiting ?: return false
            try {
                keep.put(key, held)
            } catch (failed: Exception) {
                return false
            }
            change { it.copy(held = it.held.filter { (k, _) -> k != key } + (key to held), line = "“${held.item.text}” not added yet: " + lineOf(e)) }
            return true
        }

        private suspend fun createNow(title: String, chosen: Long, dueDate: String?, sending: () -> Unit): String? {
            val project = chosen.takeIf { it != 0L } ?: ask { target(model) } ?: calls.user(::guard).settings.defaultProject.also { found ->
                ask { change { it.copy(defaultProject = found) } }
            }
            return if (project == 0L) {
                NO_PROJECT
            } else {
                val body = buildJsonObject {
                    put("title", title)
                    if (dueDate != null) put("due_date", dueDate)
                }
                sending()
                val task = calls.create(::guard, project, body)
                ask {
                    val added = itemOf(task, model.projects.firstOrNull { it.id == project }?.title.orEmpty())
                    // Added before anything was read, its project is not listed yet.
                    change { it.copy(server = place(withListOf(it.server, added), added), taken = it.taken + Taken(added, true)) }
                    keep()
                }
                null
            }
        }

        // Counts the new tasks held in this session, so two in one millisecond keep apart.
        private var adds = 0

        // Whether [failed] means the change can wait: the server could not be reached, and the
        // change certainly never left ([notSent], or the call itself saying so).
        private fun unreached(failed: Throwable, notSent: Boolean): Boolean {
            val e = failed as? VikunjaException ?: return false
            return waiting != null && e.kind == VikunjaException.Kind.Offline && (notSent || e.notSent)
        }

        // A step. Keeps a change to send later under [key], shown as made, the line saying whether
        // the phone is [offline] or the server did not answer; false when it cannot be kept
        // (signed out, or storage refusing), and then it fails as before.
        fun hold(key: String, item: TodoItem, add: Boolean, project: Long = 0, due: String? = null, offline: Boolean = true): Boolean {
            val keep = waiting ?: return false
            val (server, user) = account.owner() ?: return false
            val held = Held("$server|$user", item, add, project, due)
            try {
                keep.put(key, held)
            } catch (e: Exception) {
                return false
            }
            change { it.copy(held = it.held.filter { (k, _) -> k != key } + (key to held), line = if (offline) WAITING else WAITING_UNREACHABLE) }
            return true
        }

        // A step. Holds a new task, standing in the list it goes to until the server lists it; 0
        // when that is not known yet, and then the default one once sent.
        private fun holdAdd(key: String, title: String, project: Long, due: String?, offline: Boolean): Boolean {
            val target = project.takeIf { it != 0L } ?: target(model) ?: 0L
            val listName = model.projects.firstOrNull { it.id == target }?.title.orEmpty()
            val dueMillis = due?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
            val item = TodoItem("$WAITING_ITEM$key", target.toString(), title, checked = false, dueMillis = dueMillis, listName = listName)
            // Kept with the list it shows in, so it is added there whatever is chosen meanwhile.
            return hold(key, item, add = true, target, due, offline)
        }

        // In the change lane: each change waiting, in the order made, leaving the waiting list as
        // it goes out, so none is ever sent twice; one that still cannot go is held again.
        suspend fun sendHeld() {
            val all = ask { model.held }
            for ((key, held) in all) {
                // Sent only once off the waiting list: one that cannot be taken off it stays held
                // rather than risk going out again at the next start.
                val off = ask {
                    try {
                        waiting?.remove(key)
                        change { it.copy(held = it.held.filter { (k, _) -> k != key }, line = null) }
                        true
                    } catch (e: Exception) {
                        false
                    }
                }
                if (!off) continue
                if (held.add) {
                    val line = create(held.item.text, dueToday = false, project = held.project, due = held.due, key = key, again = held)
                    if (line != null) ask { change { it.copy(line = line) } }
                } else {
                    val id = held.item.id.toLongOrNull() ?: continue
                    val tick = Tick(held.item)
                    ask { change { it.copy(pending = it.pending + tick) } }
                    send(tick, id, held.item.checked)
                }
            }
        }

        // The kept tasks, once: only what was read for this same user on this same server, with
        // what the server took since this session began made again over them.
        fun load() {
            if (model.loaded) {
                if (model.held.isEmpty()) change { it.copy(held = readHeld()) }
                return
            }
            val kept = readKept()
            val held = readHeld()
            change {
                if (kept == null) {
                    it.copy(loaded = true, held = held)
                } else {
                    it.copy(
                        loaded = true,
                        held = held,
                        server = withTaken(kept.lists, it.taken),
                        projects = kept.projects,
                        defaultProject = it.defaultProject ?: kept.defaultProject,
                        savedAt = it.savedAt ?: kept.savedAt,
                    )
                }
            }
            if (model.taken.isNotEmpty()) keep()
        }

        // What the server has, kept for the next start: never what is still on its way. Not before
        // the kept tasks have been read (they would be written over unread), nor while the default
        // project is unknown (it would be kept as none).
        private fun keep() {
            val now = model
            if (!now.loaded) return
            val default = now.defaultProject ?: return
            val (server, user) = account.owner() ?: return
            write(json.encodeToString(Kept.serializer(), Kept(server, now.server, now.projects, default, user, now.savedAt)))
        }

        // The cache only saves a read for the next start: when it cannot be written (a full disk)
        // the tasks are still shown; an old one that cannot be removed stays tied to its server and user.
        private fun write(text: String?) {
            try {
                cache.write(FILE, text)
            } catch (e: IOException) {
                // Read again from the server next time.
            }
        }
    }

    // The project new tasks go to: the one picked in settings, else the default in Vikunja (0 when
    // none is set); null while that default has not been read.
    private fun target(model: Model): Long? = (account.state.value as? VikunjaAccount.State.SignedIn)?.project?.takeIf { it != 0L } ?: model.defaultProject

    // A default project not read yet does not block: adding asks for it. Signed out, it is the
    // account's own line, the same one the section shows, so the page can show it once.
    private fun blockedLine(model: Model): String? = when (val state = account.state.value) {
        is VikunjaAccount.State.SignedOut -> state.line ?: "sign in to vikunja to add tasks"
        is VikunjaAccount.State.SignedIn -> if (target(model) == 0L) NO_PROJECT else null
    }

    // Today's last minute in the phone's zone, as the server reads times.
    private fun endOfToday(): String {
        val today = Instant.ofEpochMilli(clock()).atZone(zone()).toLocalDate()
        return today.atTime(LocalTime.of(23, 59)).atZone(zone()).toOffsetDateTime().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
    }

    // The changes waiting that were made under this same account, in the order made; those of
    // another account, whose session has gone, are let go.
    private fun readHeld(): List<Pair<String, Held>> {
        val keep = waiting ?: return emptyList()
        val (server, user) = account.owner() ?: return emptyList()
        val owner = "$server|$user"
        return try {
            val all = keep.all()
            all.filterValues { it.owner != owner }.keys.forEach { keep.remove(it) }
            all.filterValues { it.owner == owner }.toList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    // Only what was read for this same user on this same server. A cache that cannot be read or
    // understood is passed over: the tasks are read from the server instead.
    private fun readKept(): Kept? {
        val (server, user) = account.owner() ?: return null
        return try {
            val text = cache.read(FILE) ?: return null
            json.decodeFromString(Kept.serializer(), text).takeIf { it.server == server && it.user == user }?.let { it.copy(lists = unique(it.lists)) }
        } catch (e: Exception) {
            null
        }
    }

    // Each call with a current JWT; turned down, the JWT is renewed once and the call made again.
    private class ApiCalls(private val api: VikunjaApi, private val tokens: VikunjaTokens) : Calls {
        override suspend fun user(guard: () -> Unit) = authed(guard) { server, jwt -> api.user(server, jwt) }

        override suspend fun projects(guard: () -> Unit) = authed(guard) { server, jwt -> api.projects(server, jwt) }

        override suspend fun openTasks(guard: () -> Unit) = authed(guard) { server, jwt -> api.openTasks(server, jwt) }

        override suspend fun task(guard: () -> Unit, id: Long) = authed(guard) { server, jwt -> api.task(server, jwt, id) }

        override suspend fun update(guard: () -> Unit, id: Long, task: JsonObject) {
            authed(guard) { server, jwt -> api.update(server, jwt, id, task) }
        }

        override suspend fun create(guard: () -> Unit, project: Long, body: JsonObject) = authed(guard) { server, jwt -> api.create(server, jwt, project, body) }

        // [guard] runs again once each JWT is in hand: an account change while one was fetched or
        // renewed would otherwise send this account's call with the next account's JWT.
        private suspend fun <T> authed(guard: () -> Unit, call: suspend (HttpUrl, String) -> T): T {
            guard()
            val (server, jwt) = tokens.current()
            guard()
            return try {
                call(server, jwt)
            } catch (e: VikunjaException) {
                if (e.kind != VikunjaException.Kind.SignedOut) throw e
                val (again, fresh) = tokens.afterRefusal(jwt)
                guard()
                call(again, fresh)
            }
        }
    }

    companion object {
        /** How long a read stays fresh enough that a page coming to the front does not read again. */
        const val FRESH_MS = 2 * 60 * 1000L
        const val NO_PROJECT = "no default project is set in vikunja: pick one for new tasks in settings, under accounts, vikunja"
        const val WAITING = "offline: changes made here are sent once back online"
        const val WAITING_UNREACHABLE = "vikunja unreachable: changes made here are sent once it answers"
        const val NOT_SENT_YET = "not sent to vikunja yet: it can be ticked once it is"
        private const val WAITING_ITEM = "waiting-"
        private const val FILE = "tasks.json"
        private val json = Json { ignoreUnknownKeys = true }

        internal fun itemOf(task: VikunjaTask, project: String) = TodoItem(
            id = task.id.toString(),
            listId = task.projectId.toString(),
            text = task.title,
            checked = task.done,
            dueMillis = task.dueMillis,
            listName = project,
            priority = task.priority,
            labels = task.labels.orEmpty().map { it.title }.filter { it.isNotBlank() },
        )

        /**
         * [project]'s title after those of the projects it sits in, "parent / child", so projects
         * of the same name in different places can be told apart. A parent not in [all] (archived,
         * or not shared) ends the path.
         */
        fun pathOf(project: VikunjaProject, all: List<VikunjaProject>): String {
            val byId = all.associateBy { it.id }
            val names = ArrayList<String>()
            var at: VikunjaProject? = project
            // Bounded, so a loop in what the server sends cannot hang the page.
            while (at != null && names.size < MOST_DEPTH) {
                val here = at
                names += here.title.ifBlank { "(no title)" }
                at = if (here.parent > 0) byId[here.parent] else null
            }
            return names.asReversed().joinToString(" / ")
        }

        private const val MOST_DEPTH = 8

        /** [projects] as lists of their [tasks], in the projects' order; tasks in an archived or unknown project are left out. */
        internal fun listsOf(projects: List<VikunjaProject>, tasks: List<VikunjaTask>): List<TodoList> {
            val byProject = tasks.groupBy { it.projectId }
            return unique(
                projects.map { project ->
                    TodoList(project.id.toString(), project.title, byProject[project.id].orEmpty().map { itemOf(it, project.title) })
                },
            )
        }

        /** [lists] with each list and each task in them once, the first one kept: the pages name their rows by id, and two rows of one name stop them. */
        internal fun unique(lists: List<TodoList>): List<TodoList> {
            val seen = HashSet<String>()
            return lists.distinctBy { it.id }.map { list -> list.copy(items = list.items.filter { seen.add(it.id) }) }
        }

        /** [item] in place of the one with its id, or added to its list when it is not there. */
        internal fun place(lists: List<TodoList>, item: TodoItem): List<TodoList> {
            val there = lists.any { list -> list.items.any { it.id == item.id } }
            return lists.map { list ->
                when {
                    there -> list.copy(items = list.items.map { if (it.id == item.id) item else it })
                    list.id == item.listId -> list.copy(items = list.items + item)
                    else -> list
                }
            }
        }

        /** [lists] with [item]'s list in them, made empty when it is not listed yet (a task added before anything was read). */
        internal fun withListOf(lists: List<TodoList>, item: TodoItem): List<TodoList> =
            if (lists.any { it.id == item.listId }) lists else lists + TodoList(item.listId, item.listName, emptyList())

        /** The one line for a failure, naming only its kind. */
        fun lineOf(e: Throwable): String = when ((e as? VikunjaException)?.kind) {
            VikunjaException.Kind.SignedOut -> VikunjaAccount.SIGN_IN_AGAIN
            VikunjaException.Kind.Offline -> "cannot reach vikunja"
            else -> "vikunja answered with an error"
        }
    }
}
