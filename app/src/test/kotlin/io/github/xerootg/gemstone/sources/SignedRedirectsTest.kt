package io.github.xerootg.gemstone.sources

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class SignedRedirectsTest {
    private lateinit var server: MockWebServer
    private lateinit var elsewhere: MockWebServer
    private val base = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
    private val sameServer = base.sameServerOnly()
    private val staysHome = base.signInStaysHome()

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
        elsewhere = MockWebServer().apply { start() }
    }

    @After
    fun stop() {
        server.shutdown()
        elsewhere.shutdown()
    }

    private fun signed(path: String) = Request.Builder().url(server.url(path))
        .header("x-api-key", "k")
        .header("Authorization", "Bearer t")
        .header("x-refresh-token", "r")
        .header("Cookie", "session=s")
        .header("User-Agent", "gemstone-test")
        .header("Range", "bytes=0-")
        .build()

    private fun OkHttpClient.get(path: String) = newCall(signed(path)).execute().use { it.code to it.body?.string() }

    private fun redirect(to: String) = MockResponse().setResponseCode(302).setHeader("Location", to)

    @Test
    fun aRedirectOnTheSameServerIsFollowedWithItsKey() {
        for (client in listOf(sameServer, staysHome)) {
            server.enqueue(redirect("/api/assets/x/original"))
            server.enqueue(MockResponse().setBody("picture"))
            assertEquals(200 to "picture", client.get("/api/assets/x/thumbnail"))
            server.takeRequest()
            val followed = server.takeRequest()
            assertEquals("k", followed.getHeader("x-api-key"))
            assertEquals("Bearer t", followed.getHeader("Authorization"))
        }
    }

    @Test
    fun aRedirectToAnotherServerIsNotFollowedForAnApiCall() {
        server.enqueue(redirect(elsewhere.url("/login").toString()))
        // Another port on the same host is another server too.
        assertEquals(302, sameServer.get("/api/albums").first)
        assertEquals(0, elsewhere.requestCount)
    }

    @Test
    fun aRedirectToAnotherServerIsFollowedWithoutTheSignIn() {
        server.enqueue(redirect(elsewhere.url("/store/song.flac").toString()))
        elsewhere.enqueue(MockResponse().setBody("music"))
        assertEquals(200 to "music", staysHome.get("/Audio/1/stream"))
        val there = elsewhere.takeRequest()
        for (name in listOf("x-api-key", "Authorization", "x-refresh-token", "Cookie")) assertNull(name, there.getHeader(name))
        // What says which part is wanted, and by what client, still goes along.
        assertEquals("bytes=0-", there.getHeader("Range"))
        assertEquals("gemstone-test", there.getHeader("User-Agent"))
    }

    @Test
    fun aSignInDroppedOnTheWayDoesNotComeBackOnTheFirstServer() {
        server.enqueue(redirect(elsewhere.url("/bounce").toString()))
        elsewhere.enqueue(redirect(server.url("/again").toString()))
        server.enqueue(MockResponse().setBody("ok"))
        assertEquals(200 to "ok", staysHome.get("/start"))
        server.takeRequest()
        assertNull(server.takeRequest().getHeader("x-api-key"))
    }

    @Test
    fun aFormGoesToNoOtherServer() {
        server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", elsewhere.url("/login").toString()))
        val form = Request.Builder().url(server.url("/login")).post("password=p".toRequestBody("application/x-www-form-urlencoded".toMediaType())).build()
        assertEquals(307, staysHome.newCall(form).execute().use { it.code })
        assertEquals(0, elsewhere.requestCount)
    }

    @Test
    fun aFormKeepsItsBodyOnTheSameServer() {
        server.enqueue(MockResponse().setResponseCode(308).setHeader("Location", "/api/login"))
        server.enqueue(MockResponse().setBody("signed in"))
        val form = Request.Builder().url(server.url("/login")).post("password=p".toRequestBody("application/x-www-form-urlencoded".toMediaType())).build()
        assertEquals("signed in", staysHome.newCall(form).execute().use { it.body?.string() })
        server.takeRequest()
        val again = server.takeRequest()
        assertEquals("POST", again.method)
        assertEquals("password=p", again.body.readUtf8())
    }

    @Test
    fun aMoveFromHttpsDownToHttpIsFollowedWithoutTheSignIn() {
        val localhost = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val serving = HandshakeCertificates.Builder().heldCertificate(localhost).build()
        val trusting = HandshakeCertificates.Builder().addTrustedCertificate(localhost.certificate).build()
        val secure = MockWebServer().apply { useHttps(serving.sslSocketFactory(), false); start() }
        try {
            secure.enqueue(redirect(elsewhere.url("/song").toString()))
            elsewhere.enqueue(MockResponse().setBody("music"))
            val client = base.newBuilder().sslSocketFactory(trusting.sslSocketFactory(), trusting.trustManager).build().signInStaysHome()
            val request = Request.Builder().url(secure.url("/song")).header("x-api-key", "k").build()
            assertEquals("music", client.newCall(request).execute().use { it.body?.string() })
            assertNull(elsewhere.takeRequest().getHeader("x-api-key"))
        } finally {
            secure.shutdown()
        }
    }

    @Test
    fun onlyTheSameHostAndPortOrTheUsualUpgradeKeepTheSignIn() {
        fun followable(from: String, to: String) = redirectFollowable(from.toHttpUrl(), to.toHttpUrl())
        assertTrue(followable("https://media.example/a", "https://media.example/b"))
        assertTrue(followable("http://media.example/a", "https://media.example/a"))
        assertFalse(followable("https://media.example/a", "http://media.example/a"))
        assertFalse(followable("https://media.example/a", "https://store.example/a"))
        assertFalse(followable("https://media.example/a", "https://media.example:8443/a"))
        assertFalse(followable("http://media.example:8096/a", "https://media.example/a"))
    }

    @Test
    fun theLastRuleSetReplacesTheOneBefore() {
        server.enqueue(redirect(elsewhere.url("/login").toString()))
        assertEquals(302, staysHome.sameServerOnly().get("/api/albums").first)
        assertEquals(0, elsewhere.requestCount)
    }
}
