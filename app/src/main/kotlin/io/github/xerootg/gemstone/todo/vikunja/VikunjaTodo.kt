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
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The tasks last read, as kept on the phone: the server they came from, and its open tasks by project. */
@Serializable
private data class Kept(val server: String, val lists: List<TodoList>, val projects: List<VikunjaProject> = emptyList(), val defaultProject: Long = 0)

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

    private val _defaultProject = MutableStateFlow(0L)

    /** The owner's default project in Vikunja, 0 when none is set. */
    val defaultProject: StateFlow<Long> = _defaultProject

    private val _addBlocked = MutableStateFlow(blockedLine())
    override val addBlocked: StateFlow<String?> = _addBlocked

    private val reads = Mutex()
    private val writes = Mutex()
    private var readAt = Long.MIN_VALUE / 2

    // Whether the kept tasks have been read from [cache] (or no longer matter, after a sign-out).
    @Volatile
    private var loaded = false

    // Ticks sent and not yet answered, by task: laid over what a read brings, so a read finishing
    // meanwhile does not undo one on screen.
    private val pending = HashMap<String, TodoItem>()

    override suspend fun refresh(manual: Boolean) = withContext(Dispatchers.IO) {
        reads.withLock { read(manual) }
    }

    private suspend fun read(manual: Boolean) {
        if (!loaded) {
            loaded = true
            readKept()?.let { kept ->
                _lists.value = overlaid(kept.lists)
                _projects.value = kept.projects
                _defaultProject.value = kept.defaultProject
            }
        }
        if (!manual && clock() - readAt < FRESH_MS) return
        _reading.value = true
        try {
            val (server, user) = authed { server, jwt -> server to api.user(server, jwt) }
            val projects = authed { at, jwt -> api.projects(at, jwt) }.filter { !it.archived }
            val tasks = authed { at, jwt -> api.openTasks(at, jwt) }
            val lists = listsOf(projects, tasks)
            readAt = clock()
            _projects.value = projects
            _defaultProject.value = user.settings.defaultProject
            _lists.value = overlaid(lists)
            _line.value = null
            cache.write(FILE, json.encodeToString(Kept.serializer(), Kept(server.toString(), lists, projects, user.settings.defaultProject)))
        } catch (e: VikunjaException) {
            _line.value = if (e.kind == VikunjaException.Kind.Offline) "cannot reach vikunja: showing what was read last" else lineOf(e)
        } finally {
            _reading.value = false
            _addBlocked.value = blockedLine()
        }
    }

    override suspend fun setChecked(item: TodoItem, checked: Boolean) = withContext(Dispatchers.IO) { check(item, checked) }

    private suspend fun check(item: TodoItem, checked: Boolean) {
        val id = item.id.toLongOrNull() ?: return
        val before = _lists.value.flatMap { it.items }.firstOrNull { it.id == item.id }
        val wanted = item.copy(checked = checked)
        synchronized(pending) { pending[item.id] = wanted }
        _lists.update { place(it, wanted) }
        try {
            // Seen through even if the page that asked goes: the server may already have it.
            withContext(NonCancellable) {
                writes.withLock {
                    authed { server, jwt ->
                        val task = api.task(server, jwt, id)
                        api.update(server, jwt, id, JsonObject(task + ("done" to JsonPrimitive(checked))))
                    }
                }
            }
            _line.value = null
        } catch (e: Exception) {
            // Put back as it was, unless a later tap of the same task has replaced this one.
            val mine = synchronized(pending) { pending[item.id] == wanted }
            if (mine) _lists.update { lists -> if (before != null) place(lists, before) else remove(lists, item.id) }
            if (e is CancellationException) throw e
            _line.value = (if (checked) "could not mark it done" else "could not mark it not done") + ": " + lineOf(e)
        } finally {
            synchronized(pending) { if (pending[item.id] == wanted) pending.remove(item.id) }
        }
    }

    override suspend fun add(text: String, dueToday: Boolean): String? = withContext(Dispatchers.IO) { create(text, dueToday) }

    private suspend fun create(text: String, dueToday: Boolean): String? {
        val title = text.trim()
        if (title.isEmpty()) return "type what to do first"
        blockedLine()?.let { return it }
        val project = target()
        return try {
            val body = buildJsonObject {
                put("title", title)
                if (dueToday) put("due_date", endOfToday())
            }
            val task = withContext(NonCancellable) { writes.withLock { authed { server, jwt -> api.create(server, jwt, project, body) } } }
            val name = _projects.value.firstOrNull { it.id == project }?.title.orEmpty()
            _lists.update { place(it, itemOf(task, name)) }
            null
        } catch (e: VikunjaException) {
            "could not add it: " + lineOf(e)
        }
    }

    override fun pageOf(item: TodoItem): String? =
        account.addresses()?.second?.toHttpUrlOrNull()?.newBuilder()?.addPathSegment("tasks")?.addPathSegment(item.id)?.build()?.toString()

    /** Drops everything read: the account is gone. Off the main thread, as it writes the cache. */
    fun clear() {
        loaded = true
        cache.write(FILE, null)
        _lists.value = emptyList()
        _projects.value = emptyList()
        _defaultProject.value = 0
        _line.value = null
        readAt = Long.MIN_VALUE / 2
        _addBlocked.value = blockedLine()
    }

    /** Says again why adding cannot be done, after the account changed. */
    fun accountChanged() {
        _addBlocked.value = blockedLine()
    }

    // A call with a current JWT; turned down, the JWT is renewed once and the call made again.
    private suspend fun <T> authed(call: suspend (HttpUrl, String) -> T): T {
        val (server, jwt) = tokens.current()
        return try {
            call(server, jwt)
        } catch (e: VikunjaException) {
            if (e.kind != VikunjaException.Kind.SignedOut) throw e
            val (again, fresh) = tokens.afterRefusal(jwt)
            call(again, fresh)
        }
    }

    private fun target(): Long = (account.state.value as? VikunjaAccount.State.SignedIn)?.project?.takeIf { it != 0L } ?: _defaultProject.value

    private fun blockedLine(): String? = when {
        account.state.value !is VikunjaAccount.State.SignedIn -> "sign in to vikunja to add tasks"
        target() == 0L -> NO_PROJECT
        else -> null
    }

    // Today's last minute in the phone's zone, as the server reads times.
    private fun endOfToday(): String {
        val today = Instant.ofEpochMilli(clock()).atZone(zone()).toLocalDate()
        return today.atTime(LocalTime.of(23, 59)).atZone(zone()).toOffsetDateTime().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
    }

    private fun overlaid(lists: List<TodoList>): List<TodoList> =
        synchronized(pending) { pending.values.toList() }.fold(lists) { all, item -> place(all, item) }

    private fun readKept(): Kept? = cache.read(FILE)?.let {
        try {
            json.decodeFromString(Kept.serializer(), it).takeIf { kept -> kept.server == account.addresses()?.first }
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
            return projects.map { project ->
                TodoList(project.id.toString(), project.title, byProject[project.id].orEmpty().map { itemOf(it, project.title) })
            }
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

        internal fun remove(lists: List<TodoList>, id: String): List<TodoList> = lists.map { list -> list.copy(items = list.items.filter { it.id != id }) }

        /** The one line for a failure, naming only its kind. */
        fun lineOf(e: Throwable): String = when ((e as? VikunjaException)?.kind) {
            VikunjaException.Kind.SignedOut -> VikunjaAccount.SIGN_IN_AGAIN
            VikunjaException.Kind.Offline -> "cannot reach vikunja"
            else -> "vikunja answered with an error"
        }
    }
}
