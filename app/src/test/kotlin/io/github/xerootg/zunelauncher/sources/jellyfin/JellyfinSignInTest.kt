package io.github.xerootg.zunelauncher.sources.jellyfin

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

class JellyfinSignInTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
    private val info = JellyfinClientInfo("1.2.3", "Test Phone")

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun stop() = server.shutdown()

    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body).setHeader("Content-Type", "application/json"))

    private fun signIn(password: String = "hunter2") =
        runBlocking { JellyfinSignIn.signIn(http, info, "dev-1", server.url("/jellyfin/").toString(), "owner", password) }

    @Test
    fun exchangesThePasswordForATokenAndKeepsOnlyThat() {
        answer(JellyfinCanned.publicInfo)
        answer(JellyfinCanned.authenticated)
        val done = signIn() as JellyfinSignInResult.Done
        assertEquals("tok-123", done.auth.token)
        assertEquals("u-1", done.auth.userId)
        assertEquals("dev-1", done.auth.deviceId)
        assertEquals("living room", done.label)
        // Nothing that prints the sign-in shows the token.
        assertFalse(done.auth.toString().contains("tok-123"))

        val first = server.takeRequest()
        assertEquals("/jellyfin/System/Info/Public", first.requestUrl!!.encodedPath)
        val second = server.takeRequest()
        assertEquals("POST", second.method)
        assertEquals("/jellyfin/Users/AuthenticateByName", second.requestUrl!!.encodedPath)
        val body = Json.parseToJsonElement(second.body.readUtf8()).jsonObject
        assertEquals("owner", body["Username"]!!.jsonPrimitive.content)
        assertEquals("hunter2", body["Pw"]!!.jsonPrimitive.content)
        // The app names itself honestly, and sends no token before it has one.
        val header = second.getHeader("Authorization")!!
        assertTrue(header.startsWith("MediaBrowser "))
        assertTrue(header.contains("Client=\"zune-launcher\""))
        assertTrue(header.contains("Version=\"1.2.3\""))
        assertTrue(header.contains("Device=\"Test+Phone\""))
        assertTrue(header.contains("DeviceId=\"dev-1\""))
        assertFalse(header.contains("Token="))
    }

    @Test
    fun aWrongPasswordSaysSo() {
        answer(JellyfinCanned.publicInfo)
        answer("Error processing request.", code = 401)
        assertEquals(troubleLine(SourceTrouble.WrongSignIn), (signIn("nope") as JellyfinSignInResult.Refused).line)
    }

    @Test
    fun aServerThatIsNotJellyfinIsNotSentThePassword() {
        answer("not found", code = 404)
        assertEquals(JellyfinSignIn.NOT_JELLYFIN, (signIn() as JellyfinSignInResult.Refused).line)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun anAnswerWithAnIdButNotJellyfinsNameIsNotSentThePassword() {
        answer("""{"Id":"x","ServerName":"other","ProductName":"Some Other Server"}""")
        assertEquals(JellyfinSignIn.NOT_JELLYFIN, (signIn() as JellyfinSignInResult.Refused).line)
        answer("""{"Id":"x"}""")
        assertEquals(JellyfinSignIn.NOT_JELLYFIN, (signIn() as JellyfinSignInResult.Refused).line)
        // One public-information read for each try, and no sign-in call.
        assertEquals(2, server.requestCount)
    }

    @Test
    fun aServerErrorIsOneLine() {
        answer("oops", code = 500)
        assertEquals(troubleLine(SourceTrouble.Failed), (signIn() as JellyfinSignInResult.Refused).line)
    }

    @Test
    fun aDeadServerIsUnreachable() {
        val gone = server.url("/").toString()
        server.shutdown()
        val refused = runBlocking { JellyfinSignIn.signIn(http, info, "d", gone, "owner", "x") } as JellyfinSignInResult.Refused
        assertEquals(troubleLine(SourceTrouble.Unreachable), refused.line)
    }

    @Test
    fun addressesAreMadeWholeAndLoseTheWebPages() {
        assertEquals("https://films.example.org/", JellyfinSignIn.addressOf("films.example.org")!!.toString())
        assertEquals("http://films.example.org:8096/", JellyfinSignIn.addressOf("http://films.example.org:8096/web/index.html#!/home")!!.toString())
        assertEquals("https://example.org/jellyfin", JellyfinSignIn.addressOf("https://example.org/jellyfin/web/")!!.toString())
        assertNull(JellyfinSignIn.addressOf("not an address"))
        assertEquals(ServerAddress.BAD_ADDRESS, (runBlocking { JellyfinSignIn.signIn(http, info, "d", "", "owner", "x") } as JellyfinSignInResult.Refused).line)
    }
}
