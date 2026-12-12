package io.github.xerootg.gemstone.nextcloud

import io.github.xerootg.gemstone.backup.InstallBox
import io.github.xerootg.gemstone.backup.MapFile
import io.github.xerootg.gemstone.sources.SecretBox
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.Credentials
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
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class NextcloudTest {
    private lateinit var server: MockWebServer
    private var now = 1_800_000_000_000L
    private val values = MapFile()
    private val box = InstallBox()
    private lateinit var account: NextcloudAccount
    private lateinit var nextcloud: Nextcloud

    private val user = """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"id":"sam","display-name":"Sam Example","email":null}}}"""
    private val capabilities = """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"version":{"major":31,"minor":0,"micro":4,"string":"31.0.4","edition":""},"capabilities":{}}}}"""
    private val granted = """{"server":"http://elsewhere.example","loginName":"sam@example.org","appPassword":"app-pass-123"}"""

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
        account = NextcloudAccount(values, box)
        val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
        nextcloud = rig(account, http)
    }

    // The pause moves the clock instead of waiting, so twenty minutes pass at once; the wall
    // clock is the same one, as only the difference between them and the deadline matters.
    private fun rig(account: NextcloudAccount, http: OkHttpClient = OkHttpClient(), waiting: NextcloudWaiting = NextcloudWaiting(values, box)) =
        Nextcloud(account, waiting, NextcloudClient(NextcloudCalls(http)), CoroutineScope(SupervisorJob() + Dispatchers.IO), { now }, { now }, { now += it })

    private fun until(done: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!done() && System.currentTimeMillis() < until) Thread.sleep(10)
    }

    @After
    fun stop() = server.shutdown()

    private fun json(body: String, code: Int = 200) = MockResponse().setResponseCode(code).setBody(body).setHeader("Content-Type", "application/json")

    private fun startAnswer() = json("""{"poll":{"token":"poll-token","endpoint":"${server.url("/login/v2/poll")}"},"login":"${server.url("/login/v2/flow/abc")}"}""")

    private fun address() = server.url("/").toString()

    private fun started(): NextcloudLoginFlow.Started {
        server.enqueue(startAnswer())
        return runBlocking { NextcloudLoginFlow(NextcloudCalls(OkHttpClient())).start(server.url("/")) }
    }

    @Test
    fun startingPostsToTheLoginFlowAsGemstoneAndOpensTheServersPage() {
        server.enqueue(startAnswer())
        val start = runBlocking { nextcloud.startSignIn(address()) }
        nextcloud.stopSignIn()
        assertEquals(Nextcloud.Start.Open(server.url("/login/v2/flow/abc").toString()), start)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/index.php/login/v2", request.requestUrl!!.encodedPath)
        assertEquals("gemstone", request.getHeader("User-Agent"))
        assertNull(request.getHeader("Authorization"))
    }

    @Test
    fun pendingAsksAreRepeatedUntilGrantedAndTheAppPasswordIsKeptSealed() {
        val started = started()
        server.takeRequest()
        server.enqueue(MockResponse().setResponseCode(404).setBody("[]"))
        server.enqueue(MockResponse().setResponseCode(404).setBody("[]"))
        server.enqueue(json(granted))
        server.enqueue(json(user))
        server.enqueue(json(capabilities))

        assertEquals(Nextcloud.Outcome.SignedIn, runBlocking { nextcloud.await(started) })

        repeat(3) {
            val poll = server.takeRequest()
            assertEquals("POST", poll.method)
            assertEquals("/index.php/login/v2/poll", poll.requestUrl!!.encodedPath)
            assertEquals("token=poll-token", poll.body.readUtf8())
        }
        val basic = Credentials.basic("sam@example.org", "app-pass-123")
        val userCall = server.takeRequest()
        assertEquals("/ocs/v2.php/cloud/user", userCall.requestUrl!!.encodedPath)
        assertEquals("json", userCall.requestUrl!!.queryParameter("format"))
        assertEquals("true", userCall.getHeader("OCS-APIRequest"))
        assertEquals(basic, userCall.getHeader("Authorization"))
        assertEquals("/ocs/v2.php/cloud/capabilities", server.takeRequest().requestUrl!!.encodedPath)

        // The address the owner typed is kept, not the one the answer named.
        assertEquals(NextcloudLogin(server.url("/"), "sam@example.org", "app-pass-123"), account.login())
        assertEquals(NextcloudAccount.State.SignedIn(address(), "sam@example.org", "Sam Example", "31.0.4"), account.state.value)
        assertEquals("sam", account.userId())
        // Only the sealed field holds the app password.
        val stored = values.map[NextcloudAccount.KEY] as String
        assertFalse("app-pass-123" in stored)
        assertFalse("app-pass-123" in Json.parseToJsonElement(stored).jsonObject.filterKeys { it != NextcloudAccount.PASSWORD_FIELD }.toString())
        assertFalse("app-pass-123" in account.login().toString())
    }

    @Test
    fun aSignInNeverGrantedRunsOutAfterTwentyMinutesAndKeepsNothing() {
        val started = started()
        server.takeRequest()
        val polls = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                polls.incrementAndGet()
                return MockResponse().setResponseCode(404)
            }
        }
        val outcome = runBlocking { nextcloud.await(started) }
        assertTrue(outcome is Nextcloud.Outcome.Problem)
        assertEquals((NextcloudLoginFlow.LIFETIME_MS / NextcloudLoginFlow.EVERY_MS).toInt(), polls.get())
        assertEquals(NextcloudAccount.State.SignedOut(), account.state.value)
        assertNull(values.map[NextcloudAccount.KEY])
    }

    @Test
    fun aServerErrorWhileWaitingIsAskedThrough() {
        val started = started()
        server.takeRequest()
        server.enqueue(MockResponse().setResponseCode(502))
        server.enqueue(json(granted))
        server.enqueue(json(user))
        server.enqueue(json(capabilities))
        assertEquals(Nextcloud.Outcome.SignedIn, runBlocking { nextcloud.await(started) })
        assertEquals("app-pass-123", account.login()?.appPassword)
    }

    @Test
    fun capabilitiesGiveTheVersionTextOrItsNumbers() {
        val parse = { body: String -> NextcloudCapabilities.of(Json.parseToJsonElement(body).jsonObject.getValue("ocs").jsonObject.getValue("data")) }
        assertEquals("31.0.4", parse(capabilities).version)
        assertEquals("30.0.1", parse("""{"ocs":{"data":{"version":{"major":30,"minor":0,"micro":1}}}}""").version)
        assertEquals(
            NextcloudUser("sam", "Sam"),
            NextcloudUser.of(Json.parseToJsonElement("""{"id":"sam","displayname":"Sam"}""")),
        )
        assertEquals(NextcloudUser("sam", "sam"), NextcloudUser.of(Json.parseToJsonElement("""{"id":"sam","display-name":null}""")))
        try {
            parse("""{"ocs":{"data":{"capabilities":{}}}}""")
            throw AssertionError("a server with no version was taken")
        } catch (e: NextcloudException) {
            assertEquals(NextcloudException.Kind.Failed, e.kind)
        }
    }

    @Test
    fun anAppPasswordTurnedDownWhenReadSignsTheAccountOutAndKeepsTheAddress() {
        account.save(NextcloudLogin(server.url("/"), "sam", "old-pass"))
        server.enqueue(json("""{"ocs":{"meta":{"statuscode":401},"data":[]}}""", 401))
        runBlocking { nextcloud.refresh() }
        assertEquals(NextcloudAccount.State.SignedOut(address(), NextcloudAccount.SIGN_IN_AGAIN), account.state.value)
        assertNull(nextcloud.trouble.value)
    }

    @Test
    fun aServerOutOfReachLeavesOneLineAndWhatWasKept() {
        account.save(NextcloudLogin(server.url("/"), "sam", "pass"))
        server.enqueue(json("oops", 500))
        runBlocking { nextcloud.refresh() }
        assertTrue(account.state.value is NextcloudAccount.State.SignedIn)
        assertEquals("nextcloud answered with an error; what is shown was read before", nextcloud.trouble.value)
    }

    @Test
    fun anAnswerTooLargeIsNotRead() {
        account.save(NextcloudLogin(server.url("/"), "sam", "pass"))
        server.enqueue(json("{\"ocs\":{\"data\":\"" + "x".repeat((NextcloudCalls.MOST_BYTES + 10).toInt()) + "\"}}"))
        runBlocking { nextcloud.refresh() }
        assertTrue(nextcloud.trouble.value != null)
    }

    @Test
    fun signingOutDeletesTheAppPasswordAtTheServerAndHere() {
        account.save(NextcloudLogin(server.url("/"), "sam", "pass-to-delete"))
        server.enqueue(json("""{"ocs":{"meta":{"status":"ok","statuscode":200},"data":[]}}"""))
        runBlocking { nextcloud.signOut() }
        val delete = server.takeRequest()
        assertEquals("DELETE", delete.method)
        assertEquals("/ocs/v2.php/core/apppassword", delete.requestUrl!!.encodedPath)
        assertEquals("true", delete.getHeader("OCS-APIRequest"))
        assertEquals(Credentials.basic("sam", "pass-to-delete"), delete.getHeader("Authorization"))
        assertEquals("gemstone", delete.getHeader("User-Agent"))
        assertEquals(NextcloudAccount.State.SignedOut(), account.state.value)
        assertNull(values.map[NextcloudAccount.KEY])
        assertNull(nextcloud.trouble.value)
    }

    @Test
    fun aSignOutTheServerDoesNotHearStillForgetsHereAndSaysWhereToRemoveIt() {
        account.save(NextcloudLogin(server.url("/"), "sam", "pass"))
        server.enqueue(MockResponse().setResponseCode(503))
        runBlocking { nextcloud.signOut() }
        assertNull(account.login())
        assertEquals(Nextcloud.NOT_DELETED, nextcloud.trouble.value)
    }

    @Test
    fun theAddressLosesPathsCopiedFromTheWebPagesAndTheSignInPageStaysOnTheServer() {
        assertEquals("https://cloud.example/", NextcloudLoginFlow.server("cloud.example/index.php/apps/files/")!!.toString())
        assertEquals("https://example.org/nextcloud", NextcloudLoginFlow.server("https://example.org/nextcloud/login")!!.toString())
        val https = NextcloudLoginFlow.server("cloud.example")!!
        assertEquals("https://cloud.example/login/v2/flow/x", NextcloudLoginFlow.pageToOpen(https, "http://cloud.example/login/v2/flow/x"))
        assertNull(NextcloudLoginFlow.pageToOpen(https, "https://other.example/login/v2/flow/x"))
        assertNull(NextcloudLoginFlow.pageToOpen(https, "intent://cloud.example"))
    }

    @Test
    fun aSignInPageOnAnotherHostIsNotOpenedAndTheLineNamesThatHost() {
        server.enqueue(json("""{"poll":{"token":"poll-token","endpoint":""},"login":"https://alias.example/login/v2/flow/abc"}"""))
        val start = runBlocking { nextcloud.startSignIn(address()) }
        assertTrue(start is Nextcloud.Start.Problem && "alias.example" in start.line)
        assertEquals(Nextcloud.SignIn.Idle, nextcloud.signIn.value)
    }

    @Test
    fun anAppPasswordThisPhoneCanNoLongerOpenSaysTheKeyStoreWasResetNotTheServer() {
        account.save(NextcloudLogin(server.url("/"), "sam", "pass"))
        // The same stored account, under a key store that was made again.
        val reset = NextcloudAccount(values, InstallBox())
        val rig = rig(reset)
        runBlocking { rig.refresh() }
        assertEquals(NextcloudAccount.State.SignedOut(address(), NextcloudAccount.KEYS_RESET), reset.state.value)
        assertEquals(0, server.requestCount)
        // A new sign-in leaves the reset behind.
        reset.save(NextcloudLogin(server.url("/"), "sam", "new-pass"))
        reset.expire(reset.login()!!)
        assertEquals(NextcloudAccount.State.SignedOut(address(), NextcloudAccount.SIGN_IN_AGAIN), reset.state.value)
    }

    @Test
    fun aReadThatEndsAfterASignOutLeavesNoLine() {
        account.save(NextcloudLogin(server.url("/"), "sam", "pass"))
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                // The owner signs out while the read is still on its way.
                account.forget()
                return MockResponse().setResponseCode(503)
            }
        }
        runBlocking { nextcloud.refresh() }
        assertNull(nextcloud.trouble.value)
    }

    @Test
    fun whyASignInRanOutIsLetGoOfOnceTheOwnerMovesOn() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.requestUrl!!.encodedPath == "/index.php/login/v2") startAnswer() else MockResponse().setResponseCode(404)
        }
        runBlocking { nextcloud.startSignIn(address()) }
        until { nextcloud.signIn.value is Nextcloud.SignIn.Ended }
        assertEquals(Nextcloud.SignIn.Ended(Nextcloud.RAN_OUT), nextcloud.signIn.value)
        assertNull(values.map[NextcloudWaiting.KEY])
        nextcloud.dismissEnded()
        assertEquals(Nextcloud.SignIn.Idle, nextcloud.signIn.value)
    }

    @Test
    fun anAppPasswordGrantedAfterTheSignInWasStoppedIsDeletedNotKept() {
        val started = started()
        server.takeRequest()
        server.enqueue(json(granted))
        server.enqueue(json("""{"ocs":{"meta":{"statuscode":200},"data":[]}}"""))
        val outcome = runBlocking { nextcloud.await(started) { false } }
        assertTrue(outcome is Nextcloud.Outcome.Problem)
        server.takeRequest()
        val delete = server.takeRequest()
        assertEquals("DELETE", delete.method)
        assertEquals("/ocs/v2.php/core/apppassword", delete.requestUrl!!.encodedPath)
        assertEquals(Credentials.basic("sam@example.org", "app-pass-123"), delete.getHeader("Authorization"))
        assertEquals(NextcloudAccount.State.SignedOut(), account.state.value)
    }

    @Test
    fun anAppPasswordTheKeyStoreCannotSealIsDeletedAndSaysSo() {
        val broken = object : SecretBox {
            override fun seal(plain: String): String = throw IllegalStateException("key store unavailable")

            override fun open(sealed: String): String? = null
        }
        val rig = rig(NextcloudAccount(MapFile(), broken))
        val started = started()
        server.takeRequest()
        server.enqueue(json(granted))
        server.enqueue(json("""{"ocs":{"meta":{"statuscode":200},"data":[]}}"""))
        assertEquals(Nextcloud.Outcome.Problem(Nextcloud.NOT_SEALED), runBlocking { rig.await(started) })
        server.takeRequest()
        assertEquals("DELETE", server.takeRequest().method)
    }

    @Test
    fun aSignOutThatFailsAfterANewSignInLeavesNoLineOnIt() {
        account.save(NextcloudLogin(server.url("/"), "sam", "old-pass"))
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                // A new sign-in finishes while the old app password's deletion is still on its way.
                account.save(NextcloudLogin(server.url("/"), "sam", "new-pass"))
                return MockResponse().setResponseCode(503)
            }
        }
        runBlocking { nextcloud.signOut() }
        assertNull(nextcloud.trouble.value)
    }

    @Test
    fun aSignInWaitingWhenTheLauncherIsClosedIsPickedUpAgainAndSignsIn() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.requestUrl!!.encodedPath == "/index.php/login/v2") startAnswer() else MockResponse().setResponseCode(404)
        }
        val held = MapFile()
        // The pause waits for real here, so the wait is still under way when the phone closes the
        // launcher, which ends its scope without anything else running.
        val process = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val closing = Nextcloud(
            NextcloudAccount(held, box), NextcloudWaiting(held, box), NextcloudClient(NextcloudCalls(OkHttpClient())),
            process, { now }, { now }, { Thread.sleep(50) },
        )
        runBlocking { closing.startSignIn(address()) }
        process.cancel()
        // Kept on disk with the token sealed.
        assertFalse("poll-token" in held.map[NextcloudWaiting.KEY] as String)

        // A new launcher on the same files, ten minutes on; the owner has granted access meanwhile.
        now += 10 * 60_000L
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.requestUrl!!.encodedPath) {
                "/index.php/login/v2/poll" -> json(granted)
                "/ocs/v2.php/cloud/user" -> json(user)
                "/ocs/v2.php/cloud/capabilities" -> json(capabilities)
                else -> MockResponse().setResponseCode(404)
            }
        }
        val again = NextcloudAccount(held, box)
        val reopened = rig(again, waiting = NextcloudWaiting(held, box))
        reopened.resume()
        until { again.state.value is NextcloudAccount.State.SignedIn && reopened.signIn.value is Nextcloud.SignIn.Idle }
        assertEquals("app-pass-123", again.login()?.appPassword)
        assertNull(held.map[NextcloudWaiting.KEY])
    }

    @Test
    fun aSignInWaitingWhoseTimeRanOutWhileClosedSaysItWasLostAndWhereToRemoveIt() {
        NextcloudWaiting(values, box).save(started(), now - 1)
        nextcloud.resume()
        until { nextcloud.signIn.value is Nextcloud.SignIn.Ended }
        assertEquals(Nextcloud.SignIn.Ended(Nextcloud.LOST), nextcloud.signIn.value)
        assertNull(values.map[NextcloudWaiting.KEY])
        // Only the start was ever sent.
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aSignInWaitingThatTheKeyStoreCanNoLongerOpenSaysItWasLost() {
        NextcloudWaiting(values, InstallBox()).save(started(), now + 60_000L)
        nextcloud.resume()
        until { nextcloud.signIn.value is Nextcloud.SignIn.Ended }
        assertEquals(Nextcloud.SignIn.Ended(Nextcloud.LOST), nextcloud.signIn.value)
    }

    @Test
    fun stoppingASignInForgetsItOnDisk() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.requestUrl!!.encodedPath == "/index.php/login/v2") startAnswer() else MockResponse().setResponseCode(404)
        }
        val slow = Nextcloud(
            account, NextcloudWaiting(values, box), NextcloudClient(NextcloudCalls(OkHttpClient())),
            CoroutineScope(SupervisorJob() + Dispatchers.IO), { now }, { now }, { Thread.sleep(50) },
        )
        runBlocking { slow.startSignIn(address()) }
        assertTrue(values.map[NextcloudWaiting.KEY] != null)
        slow.stopSignIn()
        assertNull(values.map[NextcloudWaiting.KEY])
        assertEquals(Nextcloud.SignIn.Idle, slow.signIn.value)
    }

    @Test
    fun aPlainHttpAddressTheServerSendsToHttpsSaysToTypeHttps() {
        server.enqueue(MockResponse().setResponseCode(301).setHeader("Location", server.url("/index.php/login/v2").newBuilder().scheme("https").build()))
        val start = runBlocking { nextcloud.startSignIn(address()) }
        assertTrue(start is Nextcloud.Start.Problem && "https://" in start.line)
        assertNull(values.map[NextcloudWaiting.KEY])
    }

    @Test
    fun aSignOutTheServerDoesNotHearStillSaysSoAfterANewSignInFailsToStart() {
        account.save(NextcloudLogin(server.url("/"), "sam", "pass"))
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                // The owner tries a new sign-in, which does not start, while the deletion is on its way.
                runBlocking { nextcloud.startSignIn("bad address with spaces") }
                return MockResponse().setResponseCode(503)
            }
        }
        runBlocking { nextcloud.signOut() }
        assertEquals(Nextcloud.NOT_DELETED, nextcloud.trouble.value)
    }
}
