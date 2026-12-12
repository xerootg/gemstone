package io.github.xerootg.gemstone.todo.vikunja

import io.github.xerootg.gemstone.automation.ActionHttp
import io.github.xerootg.gemstone.backup.MapBlobs
import io.github.xerootg.gemstone.net.FakeNetwork
import io.github.xerootg.gemstone.net.Reach
import io.github.xerootg.gemstone.net.WaitingWrites
import io.github.xerootg.gemstone.net.gatedClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/** Ticks and new tasks made while Vikunja cannot be reached wait on the phone and go once, when back. */
class VikunjaWaitingTest {
    private lateinit var server: MockWebServer
    private lateinit var rig: VikunjaRig
    private val network = FakeNetwork()
    private val blobs = MapBlobs()
    private lateinit var vikunja: Vikunja

    private val user = """{"id":7,"username":"sam","settings":{"default_project_id":3}}"""
    private val projects = """[{"id":3,"title":"Inbox","is_archived":false},{"id":4,"title":"House","is_archived":false}]"""
    private val tasks = """[{"id":11,"title":"Bins out","done":false,"project_id":4}]"""

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
        rig = VikunjaRig(server)
        rig.signedIn(VikunjaSession(rig.freshJwt(), "r1"))
        vikunja = make()
    }

    @After
    fun stop() = server.shutdown()

    // The to-do as the app makes it, its calls held to the fake network.
    private fun make(): Vikunja {
        val calls = ActionHttp(gatedClient(network))
        return Vikunja(rig.account, VikunjaApi(calls.read, calls.send), rig.cache, WaitingWrites(blobs, "vikunja.json", Held.serializer())) { rig.now }
    }

    private val todo get() = vikunja.todo

    private fun read() {
        server.enqueue(json(user))
        server.enqueue(json(projects))
        server.enqueue(json(tasks))
        runBlocking { todo.refresh(manual = true) }
        repeat(3) { server.takeRequest() }
    }

    private fun items() = todo.lists.value.flatMap { it.items }

    @Test
    fun aTickOfflineWaitsStillShownAndIsSentOnceWhenBack() = runBlocking {
        read()
        network.reach.value = Reach.None
        val bins = items().single { it.id == "11" }
        todo.setChecked(bins, true)
        todo.idle()
        assertEquals(true, items().single { it.id == "11" }.checked)
        assertEquals(VikunjaTodo.WAITING, todo.line.value)
        assertEquals(0, server.requestCount - 3)

        // Kept on the phone, so the app closing and opening again keeps it.
        assertTrue(blobs.read("vikunja.json")!!.contains("tick:11"))
        vikunja = make()
        network.reach.value = Reach.Internet
        server.enqueue(json("""{"id":11,"title":"Bins out","done":false,"project_id":4}"""))
        server.enqueue(json("""{"id":11,"title":"Bins out","done":true,"project_id":4}"""))
        todo.sendWaiting()
        todo.idle()
        val sent = generateSequence { server.takeRequest(1, TimeUnit.SECONDS) }.toList()
        val updates = sent.filter { it.method == "POST" && it.path == "/api/v1/tasks/11" }
        assertEquals(1, updates.size)
        assertEquals(true, Json.parseToJsonElement(updates.single().body.readUtf8()).jsonObject["done"]!!.jsonPrimitive.content.toBoolean())
        assertNull(blobs.read("vikunja.json"))
        // Nothing left to send a second time.
        todo.sendWaiting()
        todo.idle()
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun aTickTheServerMissedWhileThePhoneStayedOnlineIsSentOnceItAnswersAgain() = runBlocking {
        read()
        // Vikunja restarting: nothing listens on its port, while the phone's network is fine.
        val port = server.port
        server.shutdown()
        todo.setChecked(items().single { it.id == "11" }, true)
        todo.idle()
        assertEquals(true, items().single { it.id == "11" }.checked)
        // Not "offline": the phone has its network, the server did not answer.
        assertEquals(VikunjaTodo.WAITING_UNREACHABLE, todo.line.value)

        // Back: the next read that works sends what waited, without the network changing.
        server = MockWebServer().apply { start(port) }
        server.enqueue(json(user))
        server.enqueue(json(projects))
        server.enqueue(json(tasks))
        server.enqueue(json("""{"id":11,"title":"Bins out","done":false,"project_id":4}"""))
        server.enqueue(json("""{"id":11,"title":"Bins out","done":true,"project_id":4}"""))
        todo.refresh(manual = true)
        todo.idle()
        val sent = generateSequence { server.takeRequest(1, TimeUnit.SECONDS) }.toList()
        assertEquals(1, sent.count { it.method == "POST" && it.path == "/api/v1/tasks/11" })
        assertNull(blobs.read("vikunja.json"))
        todo.sendWaiting()
        todo.idle()
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun aTaskAddedOfflineShowsAndIsAddedOnceWhenBack() = runBlocking {
        read()
        network.reach.value = Reach.None
        assertNull(todo.add("Call the plumber", dueToday = false))
        todo.idle()
        assertTrue(items().any { it.text == "Call the plumber" })
        // Not on the server yet, it cannot be ticked, and a tap says why.
        todo.setChecked(items().single { it.text == "Call the plumber" }, true)
        todo.idle()
        assertEquals(VikunjaTodo.NOT_SENT_YET, todo.line.value)
        network.reach.value = Reach.Internet
        server.enqueue(json("""{"id":20,"title":"Call the plumber","done":false,"project_id":3}"""))
        todo.sendWaiting()
        todo.idle()
        val created = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("PUT", created.method)
        assertEquals("/api/v1/projects/3/tasks", created.path)
        // Shown once, now as the server's own task.
        assertEquals(listOf("20"), items().filter { it.text == "Call the plumber" }.map { it.id })
        todo.sendWaiting()
        todo.idle()
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun aNewTaskWhoseAnswerNeverCameIsNotSentAgain() = runBlocking {
        read()
        network.reach.value = Reach.None
        todo.add("Call the plumber", dueToday = false)
        todo.idle()
        network.reach.value = Reach.Internet
        // It may have arrived: the connection drops after it was sent.
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        todo.sendWaiting()
        todo.idle()
        assertTrue(server.takeRequest(1, TimeUnit.SECONDS)!!.method == "PUT")
        // Said by name, since it may come long after it was typed.
        assertEquals("could not add “Call the plumber”: cannot reach vikunja", todo.line.value)
        assertNull(blobs.read("vikunja.json"))
        todo.sendWaiting()
        todo.idle()
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun aTaskWaitingWhenTheSignInIsTurnedDownKeepsWaitingAndGoesOnceSignedInAgain() = runBlocking {
        read()
        network.reach.value = Reach.None
        todo.add("Call the plumber", dueToday = false)
        todo.idle()
        // A long time offline: the sign-in needs renewing, and the server turns the renewal down.
        rig.now += 9 * 60_000
        network.reach.value = Reach.Internet
        server.enqueue(json("""{"code":16004,"message":"expired"}""", 401))
        todo.sendWaiting()
        todo.idle()
        assertEquals("/api/v1/user/token/refresh", server.takeRequest(1, TimeUnit.SECONDS)!!.requestUrl!!.encodedPath)
        // Nothing was made, so the task is still on the phone, shown, and named in the line.
        assertTrue(items().any { it.text == "Call the plumber" })
        assertTrue(blobs.read("vikunja.json")!!.contains("Call the plumber"))
        assertEquals("“Call the plumber” not added yet: " + VikunjaAccount.SIGN_IN_AGAIN, todo.line.value)

        rig.signedIn(VikunjaSession(rig.freshJwt(), "r2"))
        server.enqueue(json("""{"id":20,"title":"Call the plumber","done":false,"project_id":3}"""))
        todo.sendWaiting()
        todo.idle()
        val sent = generateSequence { server.takeRequest(1, TimeUnit.SECONDS) }.toList()
        assertEquals(1, sent.count { it.method == "PUT" && it.path == "/api/v1/projects/3/tasks" })
        assertNull(blobs.read("vikunja.json"))
    }

    @Test
    fun signingOutLetsEveryWaitingChangeGo() = runBlocking {
        read()
        network.reach.value = Reach.None
        todo.add("Call the plumber", dueToday = false)
        todo.idle()
        assertTrue(blobs.read("vikunja.json") != null)
        vikunja.signOut()
        assertNull(blobs.read("vikunja.json"))
    }
}
