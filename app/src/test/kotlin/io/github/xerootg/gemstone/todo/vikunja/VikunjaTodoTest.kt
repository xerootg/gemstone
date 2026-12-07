package io.github.xerootg.gemstone.todo.vikunja

import io.github.xerootg.gemstone.todo.TodoItem
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId

class VikunjaTodoTest {
    private lateinit var server: MockWebServer
    private lateinit var rig: VikunjaRig

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
        rig = VikunjaRig(server)
        rig.signedIn(VikunjaSession(rig.freshJwt(), "r1"))
    }

    @After
    fun stop() = server.shutdown()

    private val todo get() = rig.vikunja.todo
    private val user = """{"id":7,"username":"sam","settings":{"default_project_id":3}}"""
    private val projects = """[{"id":3,"title":"Inbox","is_archived":false},{"id":4,"title":"House","is_archived":false},{"id":9,"title":"Old","is_archived":true}]"""
    private val tasks = """[
        {"id":11,"title":"Bins out","done":false,"due_date":"2027-01-15T18:00:00-08:00","priority":3,"project_id":4,"labels":[{"id":1,"title":"chores"}]},
        {"id":12,"title":"Someday","done":false,"due_date":"0001-01-01T00:00:00Z","priority":0,"project_id":3,"labels":null},
        {"id":13,"title":"In an old project","done":false,"due_date":null,"project_id":9},
        {"id":14,"title":"Already done","done":true,"due_date":"2027-01-15T09:00:00Z","project_id":3}
    ]"""

    private fun read(tasksAnswer: String = tasks) {
        server.enqueue(json(user))
        server.enqueue(json(projects))
        server.enqueue(json(tasksAnswer))
        runBlocking { todo.refresh(manual = true) }
    }

    private fun items() = todo.lists.value.flatMap { it.items }

    @Test
    fun tasksAreReadAcrossProjectsWithDueDatePriorityDoneStateProjectAndLabels() {
        read()
        server.takeRequest()
        server.takeRequest()
        val listed = server.takeRequest().requestUrl!!
        assertEquals("/api/v1/tasks", listed.encodedPath)
        assertEquals("done = false", listed.queryParameter("filter"))
        assertEquals("1", listed.queryParameter("page"))

        assertEquals(listOf("Inbox", "House"), todo.lists.value.map { it.title })
        val bins = items().single { it.id == "11" }
        assertEquals(TodoItem("11", "4", "Bins out", false, OffsetDateTime.parse("2027-01-15T18:00:00-08:00").toInstant().toEpochMilli(), "House", 3, listOf("chores")), bins)
        // The zero time is no due date.
        assertNull(items().single { it.id == "12" }.due)
        // Archived projects and done tasks are left out, whatever an older server sends.
        assertEquals(setOf("11", "12"), items().map { it.id }.toSet())
        assertEquals(3L, todo.defaultProject.value)
        assertEquals(listOf(3L, 4L), todo.projects.value.map { it.id })
        assertNull(todo.line.value)
    }

    @Test
    fun anOlderServerIsAskedAtTasksAll() {
        server.enqueue(json(user))
        server.enqueue(json(projects))
        server.enqueue(json("""{"message":"Not Found"}""", 404))
        server.enqueue(json(tasks))
        runBlocking { todo.refresh(manual = true) }
        repeat(3) { server.takeRequest() }
        assertEquals("/api/v1/tasks/all", server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(2, items().size)
    }

    @Test
    fun everyPageIsReadUntilTheLastOne() {
        val page1 = (1..50).joinToString(",", "[", "]") { """{"id":$it,"title":"t$it","project_id":3}""" }
        server.enqueue(json(user))
        server.enqueue(json(projects))
        server.enqueue(json(page1).addHeader("x-pagination-total-pages", "2"))
        server.enqueue(json("""[{"id":51,"title":"t51","project_id":3}]""").addHeader("x-pagination-total-pages", "2"))
        runBlocking { todo.refresh(manual = true) }
        assertEquals(51, items().size)
        repeat(3) { server.takeRequest() }
        assertEquals("2", server.takeRequest().requestUrl!!.queryParameter("page"))
    }

    @Test
    fun aPageShowingAgainSoonAfterDoesNotReadAgainButAskingDoes() {
        read()
        runBlocking { todo.refresh(manual = false) }
        assertEquals(3, server.requestCount)
        rig.now += VikunjaTodo.FRESH_MS
        rig.signedIn(VikunjaSession(rig.freshJwt(), "r1"))
        read()
        assertEquals(6, server.requestCount)
    }

    @Test
    fun whatWasReadIsKeptForTheNextStartAndGoesWithSignOut() {
        read()
        val again = VikunjaTodo(rig.account, rig.api, VikunjaTokens(rig.account, rig.api) { rig.now }, rig.cache, { rig.now })
        assertEquals(todo.lists.value, again.lists.value)
        server.enqueue(json("{}"))
        runBlocking { rig.vikunja.signOut() }
        assertTrue(rig.cache.map.isEmpty())
        assertTrue(todo.lists.value.isEmpty())
    }

    @Test
    fun aTickIsSentAsTheWholeTaskWithDoneSetAndShowsAtOnce() {
        read()
        repeat(3) { server.takeRequest() }
        val bins = items().single { it.id == "11" }
        server.enqueue(json("""{"id":11,"title":"Bins out","description":"<p>the green one</p>","done":false,"project_id":4,"repeat_after":0}"""))
        server.enqueue(json("""{"id":11,"title":"Bins out","done":true,"project_id":4}"""))
        runBlocking { todo.setChecked(bins, true) }

        assertEquals("/api/v1/tasks/11", server.takeRequest().requestUrl!!.encodedPath)
        val write = server.takeRequest()
        assertEquals("POST", write.method)
        assertEquals("/api/v1/tasks/11", write.requestUrl!!.encodedPath)
        val body = Json.parseToJsonElement(write.body.readUtf8()).jsonObject
        assertEquals("true", body["done"]!!.jsonPrimitive.content)
        // Every field the server gave goes back, so nothing is cleared.
        assertEquals("<p>the green one</p>", body["description"]!!.jsonPrimitive.content)
        assertTrue(items().single { it.id == "11" }.checked)
        assertNull(todo.line.value)
    }

    @Test
    fun aTickTheServerDoesNotTakeIsUndoneWithOneLine() {
        read()
        val bins = items().single { it.id == "11" }
        server.enqueue(json("""{"id":11,"title":"Bins out","done":false,"project_id":4}"""))
        server.enqueue(json("""{"message":"Internal error"}""", 500))
        runBlocking { todo.setChecked(bins, true) }
        assertFalse(items().single { it.id == "11" }.checked)
        assertEquals("could not mark it done: vikunja answered with an error", todo.line.value)
    }

    @Test
    fun untickingATaskNoLongerListedPutsItBackAndARefusalTakesItOutAgain() {
        read()
        val bins = items().single { it.id == "11" }
        // Read again after it was done elsewhere: it is gone from the lists.
        rig.now += VikunjaTodo.FRESH_MS
        read(tasksAnswer = "[]")
        assertTrue(items().isEmpty())
        server.enqueue(json("""{"id":11,"done":true}"""))
        server.enqueue(json("""{"id":11,"done":false}"""))
        runBlocking { todo.setChecked(bins.copy(checked = true), false) }
        assertEquals(listOf("11"), items().map { it.id })
        assertFalse(items().single().checked)

        server.enqueue(json("", 503))
        runBlocking { todo.setChecked(items().single(), true) }
        assertFalse(items().single().checked)
        assertNotNull(todo.line.value)
    }

    @Test
    fun quickAddGoesToTheDefaultProjectWithItsTitleAndTodaysDueDate() {
        read()
        repeat(3) { server.takeRequest() }
        server.enqueue(json("""{"id":20,"title":"Call the vet","project_id":3,"due_date":"2027-01-01T23:59:00Z"}"""))
        assertNull(runBlocking { todo.add("  Call the vet ", dueToday = true) })
        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertEquals("/api/v1/projects/3/tasks", put.requestUrl!!.encodedPath)
        val body = Json.parseToJsonElement(put.body.readUtf8()).jsonObject
        assertEquals("Call the vet", body["title"]!!.jsonPrimitive.content)
        val due = OffsetDateTime.parse(body["due_date"]!!.jsonPrimitive.content)
        val zone = ZoneId.systemDefault()
        assertEquals(Instant.ofEpochMilli(rig.now).atZone(zone).toLocalDate(), due.atZoneSameInstant(zone).toLocalDate())
        assertEquals(23, due.atZoneSameInstant(zone).hour)
        assertEquals(59, due.atZoneSameInstant(zone).minute)
        assertEquals("Inbox", items().single { it.id == "20" }.listName)
    }

    @Test
    fun quickAddWithoutTodayHasNoDueDateAndGoesToTheProjectPickedInSettings() {
        rig.account.chooseProject(4)
        read()
        repeat(3) { server.takeRequest() }
        server.enqueue(json("""{"id":21,"title":"Paint","project_id":4}"""))
        assertNull(runBlocking { todo.add("Paint", dueToday = false) })
        val put = server.takeRequest()
        assertEquals("/api/v1/projects/4/tasks", put.requestUrl!!.encodedPath)
        assertEquals(setOf("title"), Json.parseToJsonElement(put.body.readUtf8()).jsonObject.keys)
    }

    @Test
    fun withNoDefaultProjectAndNonePickedAddingIsBlockedAndSaysWhere() {
        server.enqueue(json("""{"username":"sam","settings":{"default_project_id":0}}"""))
        server.enqueue(json(projects))
        server.enqueue(json("[]"))
        runBlocking { todo.refresh(manual = true) }
        assertEquals(VikunjaTodo.NO_PROJECT, todo.addBlocked.value)
        assertEquals(VikunjaTodo.NO_PROJECT, runBlocking { todo.add("x", false) })
        assertEquals(3, server.requestCount)
    }

    @Test
    fun aTasksPageIsOnTheServersWebPages() {
        assertEquals(rig.address + "tasks/11", todo.pageOf(TodoItem("11", "4", "x", false)))
    }

    @Test
    fun offlineTheLastTasksStayWithALineSayingSo() {
        read()
        rig.now += VikunjaTodo.FRESH_MS
        server.shutdown()
        runBlocking { todo.refresh(manual = true) }
        assertEquals(2, items().size)
        assertEquals("cannot reach vikunja: showing what was read last", todo.line.value)
    }
}
