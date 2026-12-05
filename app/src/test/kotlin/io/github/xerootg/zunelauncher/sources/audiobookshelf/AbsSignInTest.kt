package io.github.xerootg.zunelauncher.sources.audiobookshelf

import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.sources.ServerAddress
import io.github.xerootg.zunelauncher.sources.troubleLine
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
import java.util.concurrent.TimeUnit

class AbsSignInTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun stop() = server.shutdown()

    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body).setHeader("Content-Type", "application/json"))

    private fun signIn(secret: String = "hunter2", useKey: Boolean = false, path: String = "/abs/") =
        runBlocking { AbsSignIn.signIn(http, server.url(path).toString(), "owner", secret, useKey, "dev-1") }

    @Test
    fun exchangesThePasswordForTokensAndKeepsOnlyThose() {
        answer(AbsCanned.status)
        answer(AbsCanned.login())
        val done = signIn() as AbsSignInResult.Done
        assertEquals("acc-1", done.auth.access)
        assertEquals("ref-1", done.auth.refresh)
        assertEquals("dev-1", done.auth.deviceId)
        assertEquals(server.hostName, done.label)
        // Nothing that prints the sign-in shows a token.
        assertFalse(done.auth.toString().contains("acc-1"))

        val first = server.takeRequest()
        assertEquals("/abs/status", first.requestUrl!!.encodedPath)
        assertNull("no sign-in goes to the status page", first.getHeader("Authorization"))
        val second = server.takeRequest()
        assertEquals("POST", second.method)
        assertEquals("/abs/login", second.requestUrl!!.encodedPath)
        // Asked for, the refresh token comes in the answer rather than as a cookie.
        assertEquals("true", second.getHeader("x-return-tokens"))
        val body = Json.parseToJsonElement(second.body.readUtf8()).jsonObject
        assertEquals("owner", body["username"]!!.jsonPrimitive.content)
        assertEquals("hunter2", body["password"]!!.jsonPrimitive.content)
        assertFalse(second.requestUrl.toString().contains("hunter2"))
    }

    @Test
    fun anOlderServerGivesTheTokenThatNeverExpires() {
        answer(AbsCanned.oldStatus)
        answer(AbsCanned.oldLogin)
        val done = signIn() as AbsSignInResult.Done
        assertEquals("old-1", done.auth.access)
        assertNull(done.auth.refresh)
    }

    @Test
    fun anApiKeyIsTriedOnceAndKeptAsItIs() {
        answer(AbsCanned.status)
        answer(AbsCanned.authorize)
        val done = signIn(secret = "key-9", useKey = true) as AbsSignInResult.Done
        assertEquals("key-9", done.auth.access)
        assertNull(done.auth.refresh)
        server.takeRequest()
        val check = server.takeRequest()
        assertEquals("/abs/api/authorize", check.requestUrl!!.encodedPath)
        assertEquals("Bearer key-9", check.getHeader("Authorization"))
    }

    @Test
    fun aWrongPasswordSaysSo() {
        answer(AbsCanned.status)
        answer("Unauthorized", 401)
        val refused = signIn() as AbsSignInResult.Refused
        assertEquals(troubleLine(SourceTrouble.WrongSignIn), refused.line)
    }

    @Test
    fun aWrongKeySaysSo() {
        answer(AbsCanned.status)
        answer("Unauthorized", 401)
        assertEquals(troubleLine(SourceTrouble.WrongSignIn), (signIn(useKey = true) as AbsSignInResult.Refused).line)
    }

    @Test
    fun tooManyTriesSaysToWait() {
        answer(AbsCanned.status)
        answer("Too many requests", 429)
        assertEquals(AbsSignIn.TOO_MANY, (signIn() as AbsSignInResult.Refused).line)
    }

    @Test
    fun anotherKindOfServerIsTurnedDownBeforeAnyPasswordGoesToIt() {
        answer("""{"app":"something-else","isInit":true}""")
        assertEquals(AbsSignIn.NOT_ABS, (signIn() as AbsSignInResult.Refused).line)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun noStatusPageMeansNotAudiobookshelf() {
        answer("Not found", 404)
        assertEquals(AbsSignIn.NOT_ABS, (signIn() as AbsSignInResult.Refused).line)
    }

    @Test
    fun aServerNotYetSetUpSaysSo() {
        answer(AbsCanned.notSetUp)
        assertEquals(AbsSignIn.NOT_SET_UP, (signIn() as AbsSignInResult.Refused).line)
    }

    @Test
    fun aServerErrorSaysSo() {
        answer(AbsCanned.status)
        answer("boom", 500)
        assertEquals(troubleLine(SourceTrouble.Failed), (signIn() as AbsSignInResult.Refused).line)
    }

    @Test
    fun nothingListeningSaysUnreachable() {
        val address = server.url("/").toString()
        server.shutdown()
        val refused = runBlocking { AbsSignIn.signIn(http, address, "owner", "pw", false, "dev-1") } as AbsSignInResult.Refused
        assertEquals(troubleLine(SourceTrouble.Unreachable), refused.line)
    }

    @Test
    fun addressesLoseTheWebAppsPagesButKeepTheServersOwnPath() {
        assertEquals("https://abs.example.org/", AbsSignIn.addressOf("abs.example.org")!!.toString())
        assertEquals("https://abs.example.org/audiobookshelf", AbsSignIn.addressOf("https://abs.example.org/audiobookshelf/library/lib_1")!!.toString())
        assertEquals("http://abs.example.org:13378/", AbsSignIn.addressOf("http://abs.example.org:13378/login?redirect=x")!!.toString())
        assertNull(AbsSignIn.addressOf("not an address"))
        assertEquals(ServerAddress.BAD_ADDRESS, (runBlocking { AbsSignIn.signIn(http, "", "o", "p", false, "d") } as AbsSignInResult.Refused).line)
    }

    @Test
    fun tokensPreferThePairAndFallBackToTheOldOne() {
        fun reply(json: String) = AbsClient.json.decodeFromString(LoginReply.serializer(), json)
        assertEquals(AbsAuth("acc-1", "ref-1", "d"), AbsSignIn.tokensOf(reply(AbsCanned.login()), "d"))
        // An access token without a refresh token cannot be renewed: the old token lasts longer.
        assertEquals(AbsAuth("old-1", null, "d"), AbsSignIn.tokensOf(reply(AbsCanned.login(refresh = null)), "d"))
        assertNull(AbsSignIn.tokensOf(reply("""{"user":{"id":"u"}}"""), "d"))
        assertTrue(AbsSignIn.isAbs(StatusInfo(app = "Audiobookshelf")))
        assertFalse(AbsSignIn.isAbs(StatusInfo()))
    }
}
