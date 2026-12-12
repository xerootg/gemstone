package io.github.xerootg.gemstone.nextcloud

import io.github.xerootg.gemstone.backup.InstallBox
import io.github.xerootg.gemstone.backup.MapFile
import io.github.xerootg.gemstone.sources.SignedRedirects
import io.github.xerootg.gemstone.sources.sameServerOnly
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The calls to the server, as they go over the wire; the sign-in's order of events is in NextcloudSignInTest. */
class NextcloudTest {
    private lateinit var server: MockWebServer
    private val calls = NextcloudCalls(OkHttpClient())
    private val flow = NextcloudLoginFlow(calls)
    private val client = NextcloudClient(calls)
    private val http = HttpNextcloudServer(client)

    private val user = """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"id":"sam","display-name":"Sam Example","email":null}}}"""
    private val capabilities = """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"version":{"major":31,"minor":0,"micro":4,"string":"31.0.4","edition":""},"capabilities":{}}}}"""
    private val granted = """{"server":"http://elsewhere.example","loginName":"sam@example.org","appPassword":"app-pass-123"}"""

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun stop() = server.shutdown()

    private fun json(body: String, code: Int = 200) = MockResponse().setResponseCode(code).setBody(body).setHeader("Content-Type", "application/json")

    private fun startAnswer() = json("""{"poll":{"token":"poll-token","endpoint":"${server.url("/login/v2/poll")}"},"login":"${server.url("/login/v2/flow/abc")}"}""")

    private fun <T> failure(call: suspend () -> T): Exception = try {
        runBlocking { call() }
        throw AssertionError("the call did not fail")
    } catch (e: AssertionError) {
        throw e
    } catch (e: Exception) {
        e
    }

    @Test
    fun startingPostsToTheLoginFlowAsGemstoneAndNamesTheServersPage() {
        server.enqueue(startAnswer())
        val started = runBlocking { flow.start(server.url("/")) }
        assertEquals(server.url("/login/v2/flow/abc").toString(), started.login)
        assertFalse("poll-token" in started.toString())
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/index.php/login/v2", request.requestUrl!!.encodedPath)
        assertEquals("gemstone", request.getHeader("User-Agent"))
        assertNull(request.getHeader("Authorization"))
    }

    @Test
    fun anAskIsPendingUntilGrantedAndKeepsTheAddressTyped() {
        val started = NextcloudLoginFlow.Started(server.url("/"), "page", "poll-token")
        server.enqueue(MockResponse().setResponseCode(404).setBody("[]"))
        server.enqueue(json(granted))
        assertEquals(NextcloudLoginFlow.Poll.Pending, runBlocking { flow.poll(started) })
        val poll = runBlocking { flow.poll(started) } as NextcloudLoginFlow.Poll.Granted
        // The address the owner typed is kept, not the one the answer named.
        assertEquals(NextcloudLogin(server.url("/"), "sam@example.org", "app-pass-123"), poll.login)
        assertFalse("app-pass-123" in poll.login.toString())
        repeat(2) {
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/index.php/login/v2/poll", request.requestUrl!!.encodedPath)
            assertEquals("token=poll-token", request.body.readUtf8())
        }
    }

    @Test
    fun theUserAndVersionAreReadWithTheAppPassword() {
        server.enqueue(json(user))
        server.enqueue(json(capabilities))
        val login = NextcloudLogin(server.url("/"), "sam@example.org", "app-pass-123")
        val (who, version) = runBlocking { http.describe(login) }
        assertEquals(NextcloudUser("sam", "Sam Example"), who)
        assertEquals("31.0.4", version.version)
        val userCall = server.takeRequest()
        assertEquals("/ocs/v2.php/cloud/user", userCall.requestUrl!!.encodedPath)
        assertEquals("json", userCall.requestUrl!!.queryParameter("format"))
        assertEquals("true", userCall.getHeader("OCS-APIRequest"))
        assertEquals(Credentials.basic("sam@example.org", "app-pass-123"), userCall.getHeader("Authorization"))
        assertEquals("/ocs/v2.php/cloud/capabilities", server.takeRequest().requestUrl!!.encodedPath)
    }

    @Test
    fun capabilitiesGiveTheVersionTextOrItsNumbers() {
        val parse = { body: String -> NextcloudCapabilities.of(Json.parseToJsonElement(body).jsonObject.getValue("ocs").jsonObject.getValue("data")) }
        assertEquals("31.0.4", parse(capabilities).version)
        assertEquals("30.0.1", parse("""{"ocs":{"data":{"version":{"major":30,"minor":0,"micro":1}}}}""").version)
        assertEquals(NextcloudUser("sam", "Sam"), NextcloudUser.of(Json.parseToJsonElement("""{"id":"sam","displayname":"Sam"}""")))
        assertEquals(NextcloudUser("sam", "sam"), NextcloudUser.of(Json.parseToJsonElement("""{"id":"sam","display-name":null}""")))
        val e = try {
            parse("""{"ocs":{"data":{"capabilities":{}}}}""")
            null
        } catch (e: NextcloudException) {
            e
        }
        assertEquals(NextcloudException.Kind.Failed, e?.kind)
    }

    @Test
    fun aTurnedDownAppPasswordAndAServerErrorAreToldApart() {
        val login = NextcloudLogin(server.url("/"), "sam", "pass")
        server.enqueue(json("""{"ocs":{"meta":{"statuscode":401},"data":[]}}""", 401))
        server.enqueue(json("oops", 500))
        assertEquals(NextcloudException.Kind.SignedOut, (failure { client.user(login) } as NextcloudException).kind)
        assertEquals(NextcloudException.Kind.Failed, (failure { client.user(login) } as NextcloudException).kind)
    }

    @Test
    fun anAnswerTooLargeIsNotRead() {
        server.enqueue(json("{\"ocs\":{\"data\":\"" + "x".repeat((NextcloudCalls.MOST_BYTES + 10).toInt()) + "\"}}"))
        val e = failure { client.user(NextcloudLogin(server.url("/"), "sam", "pass")) }
        assertEquals(NextcloudException.Kind.Failed, (e as NextcloudException).kind)
    }

    @Test
    fun deletingTheAppPasswordSendsADeleteWithItsOwnSignIn() {
        server.enqueue(json("""{"ocs":{"meta":{"status":"ok","statuscode":200},"data":[]}}"""))
        runBlocking { client.deleteAppPassword(NextcloudLogin(server.url("/"), "sam", "pass-to-delete")) }
        val delete = server.takeRequest()
        assertEquals("DELETE", delete.method)
        assertEquals("/ocs/v2.php/core/apppassword", delete.requestUrl!!.encodedPath)
        assertEquals("true", delete.getHeader("OCS-APIRequest"))
        assertEquals(Credentials.basic("sam", "pass-to-delete"), delete.getHeader("Authorization"))
        assertEquals("gemstone", delete.getHeader("User-Agent"))
    }

    @Test
    fun aReadRefusedByAnythingButNextcloudIsAFailureNotASignOut() {
        val login = NextcloudLogin(server.url("/"), "sam", "pass")
        server.enqueue(MockResponse().setResponseCode(401).setHeader("Content-Type", "text/html").setBody("<html>who are you</html>"))
        val proxy = runCatching { runBlocking { client.user(login) } }.exceptionOrNull()
        assertEquals(NextcloudException.Kind.Failed, (proxy as NextcloudException).kind)
        server.enqueue(json("""{"ocs":{"meta":{"status":"failure","statuscode":997,"message":"Current user is not logged in"},"data":[]}}""", code = 401))
        val ours = runCatching { runBlocking { client.user(login) } }.exceptionOrNull()
        assertEquals(NextcloudException.Kind.SignedOut, (ours as NextcloudException).kind)
    }

    @Test
    fun aDeleteAnsweredWithAnythingButOcsSuccessIsNotCountedAsDone() {
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html").setBody("<html>sign in</html>"))
        server.enqueue(json("""{"ocs":{"meta":{"status":"failure","statuscode":997},"data":[]}}"""))
        // A proxy's own refusal is not Nextcloud saying the app password is gone.
        server.enqueue(MockResponse().setResponseCode(401).setHeader("Content-Type", "text/html").setBody("<html>who are you</html>"))
        for (attempt in 1..3) {
            val e = runCatching { runBlocking { client.deleteAppPassword(NextcloudLogin(server.url("/"), "sam", "pass")) } }.exceptionOrNull()
            assertEquals(NextcloudException.Kind.Failed, (e as NextcloudException).kind)
        }
        // Nextcloud's own refusal is: the app password is already gone.
        server.enqueue(json("""{"ocs":{"meta":{"status":"failure","statuscode":997,"message":"Current user is not logged in"},"data":[]}}""", code = 401))
        val gone = runCatching { runBlocking { client.deleteAppPassword(NextcloudLogin(server.url("/"), "sam", "pass")) } }.exceptionOrNull()
        assertEquals(NextcloudException.Kind.SignedOut, (gone as NextcloudException).kind)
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
    fun aSignInPageOnAnotherHostIsNotOpenedAndNamesThatHost() {
        server.enqueue(json("""{"poll":{"token":"poll-token","endpoint":""},"login":"https://alias.example/login/v2/flow/abc"}"""))
        val e = failure { flow.start(server.url("/")) }
        assertEquals("alias.example", (e as NextcloudLoginFlow.NamedElsewhere).host)
    }

    @Test
    fun aPlainHttpAddressTheServerSendsToHttpsSaysSoWhateverTheRedirect() {
        for (code in listOf(301, 302, 307, 308)) {
            server.enqueue(MockResponse().setResponseCode(code).setHeader("Location", server.url("/index.php/login/v2").newBuilder().scheme("https").build()))
            assertTrue("$code", failure { flow.start(server.url("/")) } is NextcloudLoginFlow.HttpsOnly)
        }
    }

    @Test
    fun sendingNeverFollowsARedirectNotEvenOnTheSameServer() {
        // Following it would be a second request, which sending never makes: the answer is the redirect.
        server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", server.url("/elsewhere")))
        val e = failure { flow.start(server.url("/")) } as NextcloudException
        assertEquals(NextcloudException.Kind.Failed, e.kind)
        assertEquals(307, e.status)
        assertEquals(1, server.requestCount)
        // Whatever the client it was made from follows.
        val made = NextcloudCalls(OkHttpClient().sameServerOnly())
        assertTrue(made.send.interceptors.none { it is SignedRedirects })
        assertFalse(made.send.followRedirects)
        assertTrue(made.read.interceptors.any { it is SignedRedirects })
    }

    @Test
    fun theAccountKeepsTheAppPasswordOnlySealed() {
        val values = MapFile()
        val account = NextcloudAccount(values, InstallBox())
        account.save(NextcloudLogin(server.url("/"), "sam@example.org", "app-pass-123"))
        val stored = values.map[NextcloudAccount.KEY] as String
        assertFalse("app-pass-123" in stored)
        assertFalse("app-pass-123" in Json.parseToJsonElement(stored).jsonObject.filterKeys { it != NextcloudAccount.PASSWORD_FIELD }.toString())
        assertFalse("app-pass-123" in account.login().toString())
        // Not read yet: the name signed in with is not taken for the files' id.
        assertNull(account.userId())
    }

    @Test
    fun theCleanupListKeepsAppPasswordsOnlySealed() {
        val values = MapFile()
        val box = InstallBox()
        val cleanup = NextcloudCleanup(values, box)
        val entry = NextcloudCleanup.Entry("1", "https://cloud.example/", "sam", cleanup.seal("app-pass-123"))
        cleanup.write(listOf(entry))
        assertFalse("app-pass-123" in values.map[NextcloudCleanup.KEY] as String)
        assertFalse("app-pass-123" in entry.toString())
        assertEquals("app-pass-123", cleanup.open(cleanup.read().single().appPassword!!))
        assertNull(NextcloudCleanup(values, InstallBox()).open(entry.appPassword!!))
        cleanup.write(emptyList())
        assertNull(values.map[NextcloudCleanup.KEY])
    }
}
