package io.github.xerootg.zunelauncher.sources.subsonic

import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.sources.ServerAddress
import io.github.xerootg.zunelauncher.sources.troubleLine
import kotlinx.coroutines.runBlocking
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

class SubsonicSignInTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun stop() = server.shutdown()

    private fun address() = server.url("/").toString()

    private fun answer(body: String) = server.enqueue(MockResponse().setBody(body).setHeader("Content-Type", "application/json"))

    private fun signIn(user: String = "owner", secret: String = "hunter2", useKey: Boolean = false) =
        runBlocking { SubsonicSignIn.signIn(http, address(), user, secret, useKey) }

    @Test
    fun passwordBecomesASaltedTokenAndIsNotSent() {
        answer(Canned.ping)
        val done = signIn() as SignIn.Done
        val request = server.takeRequest().requestUrl!!
        assertEquals("/rest/ping.view", request.encodedPath)
        assertEquals("owner", request.queryParameter("u"))
        assertNull(request.queryParameter("p"))
        val salt = request.queryParameter("s")!!
        assertTrue(salt.length >= 6)
        assertEquals(SubsonicAuth.tokenFor("hunter2", salt), request.queryParameter("t"))
        assertEquals("json", request.queryParameter("f"))
        assertEquals(SubsonicClient.API_VERSION, request.queryParameter("v"))
        // What is kept is the token, not the password.
        val auth = done.auth as SubsonicAuth.Token
        assertEquals(salt, auth.salt)
        assertEquals("navidrome", done.label)
    }

    @Test
    fun knownTokenMatchesTheApiDocumentation() {
        // The API's own worked example: password "sesame", salt "c19b2d".
        assertEquals("26719a1196d2a940705a59634eb18eab", SubsonicAuth.tokenFor("sesame", "c19b2d"))
    }

    @Test
    fun wrongPasswordIsOnePlainLine() {
        answer(Canned.wrongPassword)
        val refused = signIn() as SignIn.Refused
        assertEquals(troubleLine(SourceTrouble.WrongSignIn), refused.line)
    }

    @Test
    fun serverRefusingTokensGetsThePasswordInstead() {
        answer(Canned.noTokens)
        answer(Canned.ping)
        val done = signIn() as SignIn.Done
        server.takeRequest()
        val second = server.takeRequest().requestUrl!!
        assertEquals("enc:" + SubsonicAuth.hex("hunter2".toByteArray()), second.queryParameter("p"))
        assertNull(second.queryParameter("t"))
        assertTrue(done.auth is SubsonicAuth.Password)
    }

    @Test
    fun apiKeyIsUsedOnlyWhenOffered() {
        answer(Canned.extensions("transcodeOffset"))
        assertEquals(SubsonicSignIn.NO_KEYS, (signIn(useKey = true) as SignIn.Refused).line)
        // The extension list is asked without signing in.
        assertNull(server.takeRequest().requestUrl!!.queryParameter("u"))

        answer(Canned.extensions("apiKeyAuthentication"))
        answer(Canned.ping)
        val done = signIn(secret = "key-123", useKey = true) as SignIn.Done
        server.takeRequest()
        val ping = server.takeRequest().requestUrl!!
        assertEquals("key-123", ping.queryParameter("apiKey"))
        // The API forbids a user name alongside a key.
        assertNull(ping.queryParameter("u"))
        assertTrue(done.auth is SubsonicAuth.ApiKey)
    }

    @Test
    fun deadServerIsUnreachable() {
        val gone = address()
        server.shutdown()
        val refused = runBlocking { SubsonicSignIn.signIn(http, gone, "owner", "x", false) } as SignIn.Refused
        assertEquals(troubleLine(SourceTrouble.Unreachable), refused.line)
    }

    @Test
    fun addressWithoutSchemeThatFailsOverHttpsSuggestsHttp() {
        // A plain http server reached as https: the handshake fails, and the line says what to try.
        val typed = "${server.hostName}:${server.port}"
        val refused = runBlocking { SubsonicSignIn.signIn(http, typed, "owner", "x", false) } as SignIn.Refused
        assertEquals(ServerAddress.NO_HTTPS, refused.line)
    }

    @Test
    fun serverFromBeforeExtensionsHasNoKeys() {
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(SubsonicSignIn.NO_KEYS, (signIn(useKey = true) as SignIn.Refused).line)
        answer(Canned.failed(0, "unknown method"))
        assertEquals(SubsonicSignIn.NO_KEYS, (signIn(useKey = true) as SignIn.Refused).line)
    }

    @Test
    fun somethingThatIsNotTheApiIsAnError() {
        server.enqueue(MockResponse().setBody("<html>router login</html>"))
        assertEquals(troubleLine(SourceTrouble.Failed), (signIn() as SignIn.Refused).line)
        server.enqueue(MockResponse().setResponseCode(401))
        assertEquals(troubleLine(SourceTrouble.WrongSignIn), (signIn() as SignIn.Refused).line)
    }

    @Test
    fun addressesAreMadeWhole() {
        assertEquals("https://music.example.org/", SubsonicSignIn.addressOf("music.example.org")!!.toString())
        assertEquals("http://music.example.org:4533/", SubsonicSignIn.addressOf(" http://music.example.org:4533/ ")!!.toString())
        assertEquals("https://example.org/navidrome", SubsonicSignIn.addressOf("https://example.org/navidrome/rest/")!!.toString())
        assertEquals("https://example.org/", SubsonicSignIn.addressOf("https://me:pw@example.org/?x=1")!!.toString())
        assertNull(SubsonicSignIn.addressOf(""))
        assertNull(SubsonicSignIn.addressOf("not an address"))
        assertNull(SubsonicSignIn.addressOf("ftp://example.org"))
    }

    @Test
    fun onlyPlainHttpWarns() {
        assertTrue(ServerAddress.isPlain("http://music.example.org"))
        assertFalse(ServerAddress.isPlain("https://music.example.org"))
        assertFalse(ServerAddress.isPlain("music.example.org"))
        assertFalse(ServerAddress.isPlain(""))
    }

    @Test
    fun labelIsTheServersOwnNameOrItsHost() {
        val base = SubsonicSignIn.addressOf("music.example.org")!!
        assertEquals("navidrome", SubsonicSignIn.labelOf("Navidrome", base))
        assertEquals("music.example.org", SubsonicSignIn.labelOf(null, base))
        assertEquals("music.example.org", SubsonicSignIn.labelOf(" ", base))
    }
}
