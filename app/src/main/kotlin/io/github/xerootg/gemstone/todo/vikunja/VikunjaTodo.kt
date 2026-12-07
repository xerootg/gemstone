package io.github.xerootg.gemstone.todo.vikunja

import io.github.xerootg.gemstone.sources.feeds.Blobs
import io.github.xerootg.gemstone.todo.TodoItem
import io.github.xerootg.gemstone.todo.TodoList
import io.github.xerootg.gemstone.todo.TodoSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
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
)

/** One tap of a task, told apart from an equal tap made later by being a different object. */
private class Tap(val item: TodoItem)

/**
 * The owner's Vikunja as the calendar's to-do: every project that is not archived as a list of its
 * open tasks. Tasks are read only when [refresh] is asked, by a page showing them, and kept in
 * [cache] (outside backups and the settings export) so pages show the last ones at once; the
 * cache goes with a sign-out. A tick shows at once and is undone if the server does not take it;
 * ticks of one task go out in the order made. What tasks say is never logged. The key store,
 * the stored account and the cache are only touched off the main thread: the kept tasks are read
 * by the first [refresh], not when the app starts.
 */
class VikunjaTodo(
    private val account: VikunjaAccount,
    private val api: VikunjaApi,
    private val tokens: VikunjaTokens,
    private val cache: Blobs,
    private val clock: () -> Long,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) : TodoSource {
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

    private val _addBlocked = MutableStateFlow(blockedLine())
    override val addBlocked: StateFlow<String?> = _addBlocked

    private val reads = Mutex()
    private val writes = Mutex()
    private var readAt = Long.MIN_VALUE / 2

    // Whether the kept tasks have been read from [cache] (or no longer matter, after a sign-out).
    @Volatile
    private var loaded = false

    // Counts sign-ins and sign-outs: work begun under one account is dropped under the next,
    // never sent to it, shown or kept. Changed only under [publishing], which everything shown or
    // kept is done under too, so nothing lands between the check and a sign-out.
    @Volatile
    private var epoch = 0
    private val publishing = Any()

    // The lists as the server last had them, without taps on their way: what a refused tap goes back to.
    @Volatile
    private var readLists = emptyList<TodoList>()

    // Taps sent and not yet answered, by task: laid over what a read brings, so a read finishing
    // meanwhile does not undo one on screen. And the changes the server took since the latest
    // read began, which that read may have missed. Both guarded by [pending].
    private val pending = HashMap<String, Tap>()
    private val taken = HashMap<String, TodoItem>()

    override suspend fun refresh(manual: Boolean) = withContext(Dispatchers.IO) {
        reads.withLock { read(manual) }
    }

    private suspend fun read(manual: Boolean) {
        val at = epoch
        if (!loaded) {
            readKept()?.let { kept ->
                publish(at) {
                    readLists = kept.lists
                    _lists.value = overlaid(kept.lists)
                    _projects.value = kept.projects
                    _defaultProject.value = kept.defaultProject
                    _addBlocked.value = blockedLine()
                }
            }
            // Only now, so a change finishing meanwhile cannot write over the kept tasks unread.
            loaded = true
        }
        if (!manual && clock() - readAt < FRESH_MS) return
        _reading.value = true
        try {
            // What the server took so far becomes part of what it last had, so a read that fails
            // still leaves a refused tap something true to go back to; then this read collects anew.
            publish(at) {
                synchronized(pending) {
                    readLists = confirmed(readLists)
                    taken.clear()
                }
            }
            val (server, user) = authed(at) { server, jwt -> server to api.user(server, jwt) }
            val projects = authed(at) { server, jwt -> api.projects(server, jwt) }.filter { !it.archived }
            val tasks = authed(at) { server, jwt -> api.openTasks(server, jwt) }
            publish(at) {
                val lists = confirmed(listsOf(projects, tasks))
                readAt = clock()
                readLists = lists
                _projects.value = projects
                _defaultProject.value = user.settings.defaultProject
                _lists.value = overlaid(lists)
                _line.value = null
                keep(json.encodeToString(Kept.serializer(), Kept(server.toString(), lists, projects, user.settings.defaultProject, user.id)))
            }
        } catch (e: VikunjaException) {
            publish(at) { _line.value = if (e.kind == VikunjaException.Kind.Offline) "cannot reach vikunja: showing what was read last" else lineOf(e) }
        } finally {
            _reading.value = false
            _addBlocked.value = blockedLine()
        }
    }

    override suspend fun setChecked(item: TodoItem, checked: Boolean) = withContext(Dispatchers.IO) { check(item, checked) }

    private suspend fun check(item: TodoItem, checked: Boolean) {
        val id = item.id.toLongOrNull() ?: return
        val at = epoch
        val tap = Tap(item.copy(checked = checked))
        synchronized(pending) { pending[item.id] = tap }
        _lists.update { place(it, tap.item) }
        // Seen through to its end, kept or put back, even if the page that asked goes: the server may already have it.
        withContext(NonCancellable) {
            try {
                writes.withLock {
                    authed(at) { server, jwt ->
                        val task = api.task(server, jwt, id)
                        api.update(server, jwt, id, JsonObject(task + ("done" to JsonPrimitive(checked))))
                    }
                }
                publish(at) {
                    synchronized(pending) { taken[item.id] = tap.item }
                    _line.value = null
                    keepConfirmed()
                }
            } catch (e: CancellationException) {
                // Not an answer from the server: nothing is known to put back.
                throw e
            } catch (e: Exception) {
                // Put back as the server last had it (not as an earlier tap showed it), unless a
                // later tap of the same task has replaced this one.
                val mine = synchronized(pending) { pending[item.id] === tap }
                publish(at) {
                    if (mine) _lists.update { lists -> lastConfirmed(item.id)?.let { place(lists, it) } ?: remove(lists, item.id) }
                    _line.value = (if (checked) "could not mark it done" else "could not mark it not done") + ": " + lineOf(e)
                }
            } finally {
                synchronized(pending) { if (pending[item.id] === tap) pending.remove(item.id) }
            }
        }
    }

    override suspend fun add(text: String, dueToday: Boolean): String? = withContext(Dispatchers.IO) { create(text, dueToday) }

    private suspend fun create(text: String, dueToday: Boolean): String? {
        val title = text.trim()
        if (title.isEmpty()) return "type what to do first"
        blockedLine()?.let { return it }
        val at = epoch
        // Seen through to its end even if the page that asked goes, so a task the server added is shown.
        return withContext(NonCancellable) {
            try {
                // Not read yet (nothing kept, and offline since signing in): asked for now.
                val project = target() ?: authed(at) { server, jwt -> api.user(server, jwt) }.settings.defaultProject.also { found ->
                    publish(at) {
                        _defaultProject.value = found
                        _addBlocked.value = blockedLine()
                    }
                }
                if (project == 0L) return@withContext NO_PROJECT
                val body = buildJsonObject {
                    put("title", title)
                    if (dueToday) put("due_date", endOfToday())
                }
                val task = writes.withLock { authed(at) { server, jwt -> api.create(server, jwt, project, body) } }
                val added = itemOf(task, _projects.value.firstOrNull { it.id == project }?.title.orEmpty())
                publish(at) {
                    synchronized(pending) { taken[added.id] = added }
                    // Added before anything was read, its project is not listed yet.
                    _lists.update { lists -> place(withListOf(lists, added), added) }
                    keepConfirmed()
                }
                null
            } catch (e: VikunjaException) {
                "could not add it: " + lineOf(e)
            }
        }
    }

    override fun pageOf(item: TodoItem): String? =
        account.addresses()?.second?.toHttpUrlOrNull()?.newBuilder()?.addPathSegment("tasks")?.addPathSegment(item.id)?.build()?.toString()

    /** Drops everything read: the account is gone or another has come. Off the main thread, as it writes the cache. */
    fun clear() = synchronized(publishing) {
        epoch++
        loaded = true
        synchronized(pending) {
            pending.clear()
            taken.clear()
        }
        keep(null)
        readLists = emptyList()
        _lists.value = emptyList()
        _projects.value = emptyList()
        _defaultProject.value = null
        _line.value = null
        readAt = Long.MIN_VALUE / 2
        _addBlocked.value = blockedLine()
    }

    /** Says again why adding cannot be done, after the account changed. */
    fun accountChanged() {
        _addBlocked.value = blockedLine()
    }

    // A call with a current JWT; turned down, the JWT is renewed once and the call made again.
    // Made only while the account is still the one [at] was taken under: a sign-in to another
    // account while a JWT was fetched or renewed would otherwise get this account's call.
    private suspend fun <T> authed(at: Int, call: suspend (HttpUrl, String) -> T): T {
        val (server, jwt) = still(at) { tokens.current() }
        return try {
            call(server, jwt)
        } catch (e: VikunjaException) {
            if (e.kind != VikunjaException.Kind.SignedOut) throw e
            val (again, fresh) = still(at) { tokens.afterRefusal(jwt) }
            call(again, fresh)
        }
    }

    private suspend fun <T> still(at: Int, fetch: suspend () -> T): T {
        if (epoch != at) throw VikunjaException(VikunjaException.Kind.SignedOut)
        return fetch().also { if (epoch != at) throw VikunjaException(VikunjaException.Kind.SignedOut) }
    }

    // The cache only saves a read at the next start: when it cannot be written (a full disk) the
    // tasks are still shown; an old one that cannot be removed stays tied to its server and user.
    private fun keep(text: String?) {
        try {
            cache.write(FILE, text)
        } catch (e: IOException) {
            // Read again from the server next time.
        }
    }

    // What the server has taken since the latest read, kept with that read, so a restart before
    // the next read does not undo it. Not before the kept tasks have been read (they would be
    // written over unread), nor while the default project is unknown (it would be kept as none).
    private fun keepConfirmed() {
        if (!loaded) return
        val default = _defaultProject.value ?: return
        val (server, user) = account.owner() ?: return
        val lists = synchronized(pending) { taken.values.toList() }.fold(readLists) { all, item -> place(withListOf(all, item), item) }
        keep(json.encodeToString(Kept.serializer(), Kept(server, lists, _projects.value, default, user)))
    }

    // Runs [change] only while the account is still the one [at] was taken under.
    private inline fun publish(at: Int, change: () -> Unit) = synchronized(publishing) { if (epoch == at) change() }

    // The project new tasks go to: the one picked in settings, else the default in Vikunja (0 when
    // none is set); null while that default has not been read.
    private fun target(): Long? = (account.state.value as? VikunjaAccount.State.SignedIn)?.project?.takeIf { it != 0L } ?: _defaultProject.value

    // A default project not read yet does not block: adding asks for it. Signed out, it is the
    // account's own line, the same one the section shows, so the page can show it once.
    private fun blockedLine(): String? = when (val state = account.state.value) {
        is VikunjaAccount.State.SignedOut -> state.line ?: "sign in to vikunja to add tasks"
        is VikunjaAccount.State.SignedIn -> if (target() == 0L) NO_PROJECT else null
    }

    // [id] as the server last had it: as a change it took since the latest read, else as that read.
    private fun lastConfirmed(id: String): TodoItem? =
        synchronized(pending) { taken[id] } ?: readLists.firstNotNullOfOrNull { list -> list.items.firstOrNull { it.id == id } }

    // Today's last minute in the phone's zone, as the server reads times.
    private fun endOfToday(): String {
        val today = Instant.ofEpochMilli(clock()).atZone(zone()).toLocalDate()
        return today.atTime(LocalTime.of(23, 59)).atZone(zone()).toOffsetDateTime().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
    }

    // [lists] with the changes the server has taken that a read may have missed.
    private fun confirmed(lists: List<TodoList>): List<TodoList> =
        synchronized(pending) { taken.values.toList() }.fold(lists) { all, item -> place(all, item) }

    // [lists] with the taps still on their way, as the screen shows them.
    private fun overlaid(lists: List<TodoList>): List<TodoList> =
        synchronized(pending) { pending.values.map { it.item } }.fold(lists) { all, item -> place(all, item) }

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

    companion object {
        /** How long a read stays fresh enough that a page coming to the front does not read again. */
        const val FRESH_MS = 2 * 60 * 1000L
        const val NO_PROJECT = "no default project is set in vikunja: pick one for new tasks in settings, under accounts, vikunja"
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

        internal fun remove(lists: List<TodoList>, id: String): List<TodoList> = lists.map { list -> list.copy(items = list.items.filter { it.id != id }) }

        /** The one line for a failure, naming only its kind. */
        fun lineOf(e: Throwable): String = when ((e as? VikunjaException)?.kind) {
            VikunjaException.Kind.SignedOut -> VikunjaAccount.SIGN_IN_AGAIN
            VikunjaException.Kind.Offline -> "cannot reach vikunja"
            else -> "vikunja answered with an error"
        }
    }
}
