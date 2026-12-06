package io.github.xerootg.zunelauncher.sources.immich

import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.sources.ServerAddress
import io.github.xerootg.zunelauncher.sources.troubleLine
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class ImmichSignInTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun stop() = server.shutdown()

    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body).setHeader("Content-Type", "application/json"))

    private fun signIn(key: String = "key-123", address: String = server.url("/").toString()) = runBlocking { ImmichSignIn.signIn(http, address, key) }

    @Test
    fun theKeyIsProvedAndOnlySentOnceTheServerIsImmich() {
        answer("""{"res":"pong"}""")
        answer("""{"id":"u","name":"Sam","email":"owner@example.org"}""")
        val done = signIn() as ImmichSignInResult.Done
        assertEquals("Sam", done.user)

        val ping = server.takeRequest()
        assertEquals("/api/server/ping", ping.requestUrl!!.encodedPath)
        // The address is proved before the key goes anywhere.
        assertNull(ping.getHeader("x-api-key"))
        val me = server.takeRequest()
        assertEquals("/api/users/me", me.requestUrl!!.encodedPath)
        assertEquals("key-123", me.getHeader("x-api-key"))
    }

    @Test
    fun aRefusedKeySaysSo() {
        answer("""{"res":"pong"}""")
        answer("""{"message":"Invalid API key"}""", code = 401)
        assertEquals(ImmichSignIn.WRONG_KEY, (signIn() as ImmichSignInResult.Refused).line)
    }

    @Test
    fun aKeyWithoutThePermissionIsRefusedTheSameWay() {
        answer("""{"res":"pong"}""")
        answer("""{"message":"Missing required permission"}""", code = 403)
        assertEquals(ImmichSignIn.WRONG_KEY, (signIn() as ImmichSignInResult.Refused).line)
    }

    @Test
    fun aServerThatIsNotImmichIsNotSentTheKey() {
        answer("not found", code = 404)
        assertEquals(ImmichSignIn.NOT_IMMICH, (signIn() as ImmichSignInResult.Refused).line)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun anUnreachableServerSaysSo() {
        val address = server.url("/").toString()
        server.shutdown()
        assertEquals(troubleLine(SourceTrouble.Unreachable), (signIn(address = address) as ImmichSignInResult.Refused).line)
    }

    @Test
    fun aKeyThatCannotBeAHeaderIsTurnedDownBeforeAnyCall() {
        assertEquals(ImmichSignIn.BAD_KEY, (signIn("two words") as ImmichSignInResult.Refused).line)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun theAddressLosesTheWebPagesAndApiCopiedAlong() {
        assertEquals("https://photos.example.org/", ImmichSignIn.addressOf("photos.example.org/photos/abc")!!.toString())
        assertEquals("http://pictures.example.org:2283/", ImmichSignIn.addressOf("http://pictures.example.org:2283/api")!!.toString())
        assertEquals("https://example.org/immich", ImmichSignIn.addressOf("https://example.org/immich/albums")!!.toString())
        assertNull(ImmichSignIn.addressOf("not an address"))
        assertEquals(ServerAddress.BAD_ADDRESS, (signIn(address = "") as ImmichSignInResult.Refused).line)
    }
}
