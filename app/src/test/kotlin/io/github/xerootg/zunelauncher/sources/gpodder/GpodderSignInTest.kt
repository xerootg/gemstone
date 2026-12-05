package io.github.xerootg.zunelauncher.sources.gpodder

import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.sources.ServerAddress
import io.github.xerootg.zunelauncher.sources.troubleLine
import kotlinx.coroutines.runBlocking
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class GpodderSignInTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun stop() = server.shutdown()

    private fun answer(code: Int, body: String = "") = server.enqueue(MockResponse().setResponseCode(code).setBody(body))

    private fun signIn(address: String = server.url("/").toString()) =
        runBlocking { GpodderSignIn.signIn(http, address, "ann", "pw", "Test Phone") }

    @Test
    fun aGoodPasswordLogsInAndNamesTheDevice() {
        answer(200)
        answer(200)
        val done = signIn() as GpodderSignInResult.Done
        assertEquals("test-phone", done.auth.device)
        assertEquals("pw", done.auth.password)
        assertEquals(server.hostName, done.label)
        val login = server.takeRequest()
        assertEquals("POST", login.method)
        assertEquals("/api/2/auth/ann/login.json", login.path)
        assertEquals(Credentials.basic("ann", "pw"), login.getHeader("Authorization"))
        val device = server.takeRequest()
        assertEquals("/api/2/devices/ann/test-phone.json", device.path)
        assertEquals("""{"caption":"Test Phone","type":"mobile"}""", device.body.readUtf8())
        // The password is in no printed form of what is kept.
        assertTrue("pw" !in done.auth.toString())
    }

    @Test
    fun aWrongPasswordSaysSo() {
        answer(401)
        assertEquals(troubleLine(SourceTrouble.WrongSignIn), (signIn() as GpodderSignInResult.Refused).line)
    }

    @Test
    fun aServerWithoutLoginIsProvedByNamingTheDevice() {
        answer(404)
        answer(200)
        assertTrue(signIn() is GpodderSignInResult.Done)
    }

    @Test
    fun somethingElseAtTheAddressIsNotASyncServer() {
        answer(404)
        answer(404)
        assertEquals(GpodderSignIn.NOT_GPODDER, (signIn() as GpodderSignInResult.Refused).line)
    }

    @Test
    fun anErrorFromTheServerSaysSo() {
        answer(500)
        assertEquals(troubleLine(SourceTrouble.Failed), (signIn() as GpodderSignInResult.Refused).line)
    }

    @Test
    fun aDeadAddressTypedWithoutASchemeSuggestsPlainHttp() {
        val typed = "${server.hostName}:${server.port}"
        server.shutdown()
        assertEquals(ServerAddress.NO_HTTPS, (signIn(typed) as GpodderSignInResult.Refused).line)
    }

    @Test
    fun addressesAndDeviceNamesAreMadeWhole() {
        assertEquals("https://gpodder.net/", GpodderSignIn.addressOf("gpodder.net/api/2/")?.toString())
        assertEquals("http://sync.example.org:8080/sync", GpodderSignIn.addressOf("http://sync.example.org:8080/sync/api/2/auth")?.toString())
        assertEquals("my-phone", GpodderSignIn.deviceId("  My Phone! "))
        assertEquals("zune-launcher", GpodderSignIn.deviceId("!!!"))
    }
}
