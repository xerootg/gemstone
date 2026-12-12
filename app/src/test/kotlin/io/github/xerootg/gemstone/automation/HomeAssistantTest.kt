package io.github.xerootg.gemstone.automation

import io.github.xerootg.gemstone.automation.homeassistant.HaClient
import io.github.xerootg.gemstone.automation.homeassistant.HaSignIn
import io.github.xerootg.gemstone.automation.homeassistant.HaSignInResult
import io.github.xerootg.gemstone.automation.homeassistant.HaVerb
import io.github.xerootg.gemstone.automation.homeassistant.HomeAssistantActions
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.concurrent.TimeUnit

class HomeAssistantTest {
    private lateinit var server: MockWebServer
    private val http = ActionHttp(OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build())
    private val seen: MutableList<RecordedRequest> = Collections.synchronizedList(ArrayList())

    // What the server reports, changed by tests as the home changes.
    @Volatile private var lockState = "locked"
    @Volatile private var codeFormat = false
    @Volatile private var serviceStatus = 200
    @Volatile private var lockGone = false
    @Volatile private var askAgain = false
    @Volatile private var brokenPath: String? = null

    private fun lockJson() = """{"entity_id":"lock.front_door","state":"$lockState","attributes":{"friendly_name":"Front door"${if (codeFormat) ""","code_format":"^\\d{4}$"""" else ""}}}"""

    private fun states() = "[" + listOfNotNull(
        """{"entity_id":"scene.evening","state":"2024-01-01T00:00:00+00:00","attributes":{"friendly_name":"Evening"}}""",
        """{"entity_id":"light.kitchen","state":"on","attributes":{"friendly_name":"Kitchen"}}""",
        if (lockGone) null else lockJson(),
    ).joinToString(",") + "]"

    @Before
    fun start() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                seen += request
                if (request.getHeader("Authorization") != "Bearer good-token") return MockResponse().setResponseCode(401)
                val path = request.path.orEmpty()
                return when {
                    path == brokenPath -> MockResponse().setResponseCode(500)
                    path == "/api/" -> MockResponse().setBody("""{"message":"API running."}""")
                    path == "/api/config" -> MockResponse().setBody("""{"location_name":"Home"}""")
                    path == "/api/states" -> MockResponse().setBody(states())
                    path == "/api/states/scene.evening" -> MockResponse().setBody("""{"entity_id":"scene.evening","state":"x"}""")
                    path == "/api/states/lock.front_door" && !lockGone -> MockResponse().setBody(lockJson())
                    path.startsWith("/api/services/") && askAgain -> MockResponse().setResponseCode(503).setHeader("Retry-After", "0")
                    path.startsWith("/api/services/") -> {
                        if (serviceStatus == 200 && path == "/api/services/lock/unlock") lockState = "unlocked"
                        if (serviceStatus == 200 && path == "/api/services/lock/lock") lockState = "locked"
                        MockResponse().setResponseCode(serviceStatus).setBody("[]")
                    }
                    // Home Assistant's own answer for an entity it does not have.
                    path.startsWith("/api/states/") -> MockResponse().setResponseCode(404).setBody("""{"message":"Entity not found."}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    @After
    fun stop() = server.shutdown()

    // The time the provider's clock reads, moved by tests.
    @Volatile private var now = 0L

    private fun ha(token: String = "good-token") =
        HomeAssistantActions("ha-1", "http://home.example/", HaClient(http.read, http.send, server.url("/"), token, http.time), stepMillis = 10, followMillis = 2000, clock = { now })

    private fun services() = seen.filter { it.method == "POST" }

    private fun fireWith(ha: HomeAssistantActions, request: FireRequest): Fired = runBlocking {
        ha.fire(request).also { ha.afterFire(request, it) }
    }

    private fun listed(ha: HomeAssistantActions) = runBlocking { ha.actions() as Listing.Listed }.actions

    @Test
    fun listsScenesAndLocksOnly() {
        val actions = listed(ha())
        assertEquals(listOf("ha:scene.evening", "ha:lock.front_door"), actions.map { it.id })
        assertEquals(listOf("Evening", "Front door"), actions.map { it.name })
        assertEquals("locked", actions[1].state)
        assertEquals(Risk.Guarded, actions[1].risk)
    }

    @Test
    fun activatesAScene() {
        val ha = ha()
        val scene = listed(ha).first { it.kind == "scene" }
        assertEquals(Fired.Done("done"), fireWith(ha, (tap(scene) as Tap.Fire).request))
        val call = services().single()
        assertEquals("/api/services/scene/turn_on", call.path)
        assertEquals("""{"entity_id":"scene.evening"}""", call.body.readUtf8())
    }

    @Test
    fun unlocksAfterAConfirmationAndFollowsTheLock() {
        val ha = ha()
        val lock = listed(ha).first { it.kind == "lock" }
        val confirm = tap(lock) as Confirmation
        assertTrue(fireWith(ha, afterHold(confirm, null)) is Fired.Done)
        val call = services().single()
        assertEquals("/api/services/lock/unlock", call.path)
        assertEquals("""{"entity_id":"lock.front_door"}""", call.body.readUtf8())
        // Read back until the server reported where it settled.
        assertEquals("unlocked", ha.view.value.entities?.first { it.entityId == "lock.front_door" }?.state)
        assertTrue(ha.moving.value.isEmpty())
    }

    @Test
    fun locksWithTheCodeTyped() {
        lockState = "unlocked"
        codeFormat = true
        val ha = ha()
        val lock = listed(ha).first { it.kind == "lock" }
        assertTrue(lock.needsCode)
        assertEquals(HaVerb.LOCK, lock.verb)
        // Locking is plain, but a lock that wants a code opens the confirmation to ask for it.
        val request = afterHold(tap(lock) as Confirmation, "1234")
        assertTrue(fireWith(ha, request) is Fired.Done)
        val call = services().single()
        assertEquals("/api/services/lock/lock", call.path)
        assertEquals("""{"entity_id":"lock.front_door","code":"1234"}""", call.body.readUtf8())
    }

    @Test
    fun anUnlockThatDidNotComeThroughAConfirmationIsNotSent() {
        val ha = ha()
        // A locked lock made plain by hand: the tap fires, but the provider will not unlock unguarded.
        val unguarded = listed(ha).first { it.kind == "lock" }.copy(risk = Risk.Plain)
        assertTrue(fireWith(ha, (tap(unguarded) as Tap.Fire).request) is Fired.Failed)
        assertTrue(services().isEmpty())
    }

    @Test
    fun aFailedLockActionIsSentOnceAndShowsOnlyWhatTheServerReports() {
        serviceStatus = 500
        val ha = ha()
        val lock = listed(ha).first { it.kind == "lock" }
        val result = fireWith(ha, afterHold(tap(lock) as Confirmation, null))
        assertEquals(Fired.Failed("the server failed: 500 server error"), result)
        assertEquals(1, services().size)
        assertTrue(ha.moving.value.isEmpty())
        assertEquals("locked", ha.actionOf(ha.view.value.entities!!.first { it.entityId == "lock.front_door" }).state)
    }

    @Test
    fun aLockCallAnsweredWithRetryAfterIsNotSentAgain() {
        askAgain = true
        val ha = ha()
        val lock = listed(ha).first { it.kind == "lock" }
        val result = fireWith(ha, afterHold(tap(lock) as Confirmation, null))
        assertEquals(Fired.Failed("the server failed: 503 unavailable"), result)
        assertEquals(1, services().size)
        val scene = listed(ha).first { it.kind == "scene" }
        assertTrue(fireWith(ha, (tap(scene) as Tap.Fire).request) is Fired.Failed)
        assertEquals(2, services().size)
    }

    @Test
    fun aLockShowsItsLastKnownStateOnceTheServerCannotBeRead() {
        val ha = ha()
        listed(ha)
        server.shutdown()
        runBlocking { ha.refresh() }
        assertTrue(ha.view.value.problem!!.startsWith("cannot be reached"))
        val lock = ha.actionOf(ha.view.value.entities!!.first { it.entityId == "lock.front_door" })
        assertEquals("locked · last known just now", lock.state)
        assertNull(lock.blocked)
        assertTrue(tap(lock) is Confirmation)
    }

    @Test
    fun aLockReadLongAgoIsMarkedLastKnownUntilReadAgain() {
        val ha = ha()
        listed(ha)
        fun frontDoor() = ha.actionOf(ha.view.value.entities!!.first { it.entityId == "lock.front_door" })
        assertEquals("locked", frontDoor().state)
        // The page reopened much later: the last read is shown as what it is.
        now += 20 * 60_000
        assertEquals("locked · last known 20 min ago", frontDoor().state)
        runBlocking { ha.refreshLocks(listOf("lock.front_door")) }
        assertEquals("locked", frontDoor().state)
    }

    @Test
    fun aPollWithNothingToReadKeepsTheFailure() {
        val ha = ha()
        listed(ha)
        server.shutdown()
        runBlocking { ha.refresh() }
        val problem = ha.view.value.problem
        assertTrue(problem != null)
        runBlocking { ha.refreshLocks(emptyList()) }
        assertEquals(problem, ha.view.value.problem)
    }

    @Test
    fun aLockCodeTurnedDownSaysTheCodeMayBeWrong() {
        codeFormat = true
        serviceStatus = 400
        val ha = ha()
        val request = afterHold(tap(listed(ha).first { it.kind == "lock" }) as Confirmation, "0000")
        assertEquals(Fired.Failed("the code may not be right: refused: 400 bad request"), fireWith(ha, request))
        assertEquals(1, services().size)
    }

    @Test
    fun thePollReadsOnlyTheChosenLocks() {
        val ha = ha()
        listed(ha)
        seen.clear()
        lockState = "unlocked"
        runBlocking { ha.refreshLocks(listOf("lock.front_door")) }
        assertEquals(listOf("/api/states/lock.front_door"), seen.map { it.path })
        assertEquals("unlocked", ha.actionOf(ha.view.value.entities!!.first { it.entityId == "lock.front_door" }).state)
        // A chosen lock the server no longer has drops out.
        lockGone = true
        runBlocking { ha.refreshLocks(listOf("lock.front_door")) }
        assertNull(ha.view.value.problem)
        assertFalse(ha.view.value.entities!!.any { it.entityId == "lock.front_door" })
    }

    @Test
    fun aPollCutShortStartsTheNextOneWhereItStopped() {
        val ha = ha()
        listed(ha)
        brokenPath = "/api/states/lock.back_door"
        val ids = listOf("lock.front_door", "lock.back_door", "lock.garage")
        seen.clear()
        runBlocking { ha.refreshLocks(ids) }
        assertEquals(listOf("/api/states/lock.front_door", "/api/states/lock.back_door"), seen.map { it.path })
        // The lock after the one that failed is read first next time, so none is left unread for good.
        seen.clear()
        brokenPath = null
        runBlocking { ha.refreshLocks(ids) }
        assertEquals("/api/states/lock.garage", seen.first().path)
        assertEquals(3, seen.size)
    }

    @Test
    fun anUnlockIsNotSentWhenTheLockChangedSinceTheConfirmationOpened() {
        val ha = ha()
        val confirm = tap(listed(ha).first { it.kind == "lock" }) as Confirmation
        lockState = "unlocking"
        assertEquals(Fired.Failed("not sent: unlocking: wait for it to finish"), runBlocking { ha.fire(afterHold(confirm, null)) })
        lockState = "unlocked"
        assertEquals(Fired.Failed("not sent: the lock is unlocked now"), runBlocking { ha.fire(afterHold(confirm, null)) })
        assertTrue(services().isEmpty())
    }

    @Test
    fun aTokenThatCannotBeSentIsTurnedDownWithoutSendingIt() {
        val refused = runBlocking { HaSignIn.signIn(http.read, http.send, server.url("/").toString(), "good\ntoken", http.time) } as HaSignInResult.Refused
        assertEquals(HaSignIn.BAD_TOKEN, refused.line)
        assertTrue(seen.isEmpty())
    }

    @Test
    fun aRefusedTokenSaysSo() {
        val ha = ha(token = "wrong")
        val listing = runBlocking { ha.actions() }
        assertEquals(Listing.Failed(HomeAssistantActions.WRONG_TOKEN), listing)
        val scene = AutomationAction("ha:scene.evening", "Evening", "scene", Risk.Plain, HaVerb.ACTIVATE)
        assertEquals(Fired.Failed("not sent: " + HomeAssistantActions.WRONG_TOKEN), fireWith(ha, (tap(scene) as Tap.Fire).request))
        assertTrue(services().isEmpty())
    }

    @Test
    fun anUnreachableServerSaysSoAndNeverHangs() {
        val ha = ha()
        server.shutdown()
        val listing = runBlocking { ha.actions() } as Listing.Failed
        assertTrue(listing.line, listing.line.startsWith("cannot be reached"))
        val scene = AutomationAction("ha:scene.evening", "Evening", "scene", Risk.Plain, HaVerb.ACTIVATE)
        val fired = fireWith(ha, (tap(scene) as Tap.Fire).request) as Fired.Failed
        assertTrue(fired.line, fired.line.startsWith("not sent: cannot be reached"))
    }

    @Test
    fun anEntityThatDisappearedIsNotSent() {
        val ha = ha()
        val lock = listed(ha).first { it.kind == "lock" }
        lockGone = true
        assertEquals(Fired.Failed(HomeAssistantActions.GONE), fireWith(ha, afterHold(tap(lock) as Confirmation, null)))
        assertTrue(services().isEmpty())
        assertFalse(ha.view.value.entities!!.any { it.entityId == "lock.front_door" })
    }

    @Test
    fun signInProvesTheToken() {
        val done = runBlocking { HaSignIn.signIn(http.read, http.send, server.url("/lovelace/0").toString(), "good-token", http.time) } as HaSignInResult.Done
        assertEquals("home", done.label)
        assertEquals(server.url("/"), done.addresses.outside)
        val refused = runBlocking { HaSignIn.signIn(http.read, http.send, server.url("/").toString(), "wrong", http.time) } as HaSignInResult.Refused
        assertEquals(HaSignIn.WRONG_TOKEN, refused.line)
    }

    @Test
    fun noErrorCarriesTheToken() {
        val error = runBlocking {
            try {
                HaClient(http.read, http.send, server.url("/"), "wrong", http.time).states()
                null
            } catch (e: ActionException) {
                e
            }
        }
        assertTrue(error!!.message!!.contains("Refused"))
        assertFalse(error.message!!.contains("wrong"))
        assertFalse(error.message!!.contains(server.hostName))
        assertNull(error.cause)
    }
}
