package io.github.xerootg.gemstone.todo.vikunja

import io.github.xerootg.gemstone.backup.InstallBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class VikunjaSessionTest {
    private lateinit var server: MockWebServer
    private lateinit var rig: VikunjaRig

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
        rig = VikunjaRig(server)
    }

    @After
    fun stop() = server.shutdown()

    private val provider = OidcProvider("authentik", "authentik", "https://id.example/authorize", "abc")
    private fun found() = Vikunja.LookUp.Found(server.url("/"), server.url("/"), listOf(provider), local = false)
    private val user = """{"id":7,"username":"sam","name":"Sam","settings":{"default_project_id":3}}"""

    @Test
    fun theCodeIsTradedAtTheCallbackWithTheSameReturnAddressAndTheRefreshTokenKept() {
        val issued = rig.freshJwt()
        server.enqueue(
            json("""{"token":"$issued"}""")
                .addHeader("Set-Cookie", "vikunja_refresh_token=r1; Path=/api/v1/user/token/refresh; Max-Age=259200; HttpOnly; SameSite=Lax")
                .addHeader("Set-Cookie", "vikunja_refresh_token=r1; Path=/api/v2/user/token/refresh; Max-Age=259200; HttpOnly; SameSite=Lax"),
        )
        server.enqueue(json(user))
        val redirect = "https://tasks.example/auth/openid/authentik"
        assertNull(runBlocking { rig.vikunja.signInWithCode(found(), provider, "c0de", redirect) })

        val callback = server.takeRequest()
        assertEquals("POST", callback.method)
        assertEquals("/api/v1/auth/openid/authentik/callback", callback.requestUrl!!.encodedPath)
        val body = Json.parseToJsonElement(callback.body.readUtf8()).jsonObject
        assertEquals("c0de", body["code"]!!.jsonPrimitive.content)
        assertEquals(redirect, body["redirect_url"]!!.jsonPrimitive.content)
        assertNull(callback.getHeader("Authorization"))
        assertEquals("Bearer $issued", server.takeRequest().getHeader("Authorization"))

        assertEquals(VikunjaSession(issued, "r1"), rig.account.session())
        val state = rig.account.state.value as VikunjaAccount.State.SignedIn
        assertEquals("Sam", state.user)
        assertEquals("authentik", state.via)
        // Only the sealed session holds the tokens: nothing else stored names them.
        val stored = rig.values.map[VikunjaAccount.KEY] as String
        // (The sealed field is random text, which can hold any two letters by chance, so it is left out of the check.)
        val plain = Json.parseToJsonElement(stored).jsonObject.filterKeys { it != VikunjaAccount.SESSION_FIELD }.toString()
        assertTrue(issued !in plain && "r1" !in plain)
        assertTrue(issued !in stored)
    }

    @Test
    fun anOlderServerSetsNoRefreshTokenAndTheSessionIsTheJwtAlone() {
        val issued = rig.freshJwt()
        server.enqueue(json("""{"token":"$issued"}"""))
        server.enqueue(json(user))
        assertNull(runBlocking { rig.vikunja.signInWithCode(found(), provider, "c", "r") })
        assertEquals(VikunjaSession(issued, null), rig.account.session())
    }

    @Test
    fun aRefusedCodeKeepsNothing() {
        server.enqueue(json("""{"code":1001,"message":"bad"}""", 403))
        assertEquals("vikunja turned the sign-in down", runBlocking { rig.vikunja.signInWithCode(found(), provider, "c", "r") })
        assertTrue(rig.account.state.value is VikunjaAccount.State.SignedOut)
    }

    @Test
    fun aFreshJwtIsUsedAsItIs() {
        val issued = rig.freshJwt()
        rig.signedIn(VikunjaSession(issued, "r1"))
        val tokens = VikunjaTokens(rig.account, rig.api) { rig.now }
        assertEquals(issued, runBlocking { tokens.current() }.second)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun pastHalfItsLifeTheJwtIsRenewedWithTheRefreshTokenWhichIsReplaced() {
        val old = rig.freshJwt("old")
        rig.signedIn(VikunjaSession(old, "r1"))
        rig.now += 6 * 60_000
        val next = rig.freshJwt("next")
        server.enqueue(json("""{"token":"$next"}""").addHeader("Set-Cookie", "vikunja_refresh_token=r2; Path=/api/v1/user/token/refresh; HttpOnly"))
        val tokens = VikunjaTokens(rig.account, rig.api) { rig.now }
        assertEquals(next, runBlocking { tokens.current() }.second)

        val renew = server.takeRequest()
        assertEquals("/api/v1/user/token/refresh", renew.requestUrl!!.encodedPath)
        assertEquals("vikunja_refresh_token=r1", renew.getHeader("Cookie"))
        assertNull(renew.getHeader("Authorization"))
        assertEquals(VikunjaSession(next, "r2"), rig.account.session())
    }

    @Test
    fun onAnOlderServerTheJwtItselfIsTradedBeforeItEnds() {
        // Older servers issue long JWTs: a three-day one, two days in.
        val old = jwt(rig.now, rig.now + 3 * 86_400_000L, "old")
        rig.signedIn(VikunjaSession(old, null))
        rig.now += 2 * 86_400_000L
        val next = rig.freshJwt("next")
        server.enqueue(json("""{"token":"$next"}"""))
        val tokens = VikunjaTokens(rig.account, rig.api) { rig.now }
        assertEquals(next, runBlocking { tokens.current() }.second)

        val renew = server.takeRequest()
        assertEquals("POST", renew.method)
        assertEquals("/api/v1/user/token", renew.requestUrl!!.encodedPath)
        assertEquals("Bearer $old", renew.getHeader("Authorization"))
        assertEquals(VikunjaSession(next, null), rig.account.session())
    }

    @Test
    fun anOlderServerAnsweringWithNoJwtLeavesTheKeptOneInPlace() {
        val old = jwt(rig.now, rig.now + 3 * 86_400_000L, "old")
        rig.signedIn(VikunjaSession(old, null))
        rig.now += 2 * 86_400_000L
        server.enqueue(json("""{"token":""}"""))
        val tokens = VikunjaTokens(rig.account, rig.api) { rig.now }
        // The kept JWT still serves, and stays kept.
        assertEquals(old, runBlocking { tokens.current() }.second)
        assertEquals(VikunjaSession(old, null), rig.account.session())
    }

    @Test
    fun aRenewalTurnedDownEndsTheSessionAndAsksToSignInAgainKeepingTheAddress() {
        rig.signedIn(VikunjaSession(rig.freshJwt(), "r1"))
        rig.now += 9 * 60_000
        server.enqueue(json("""{"code":16004,"message":"expired"}""", 401))
        val tokens = VikunjaTokens(rig.account, rig.api) { rig.now }
        try {
            runBlocking { tokens.current() }
            fail("a turned-down renewal must not pass")
        } catch (e: VikunjaException) {
            assertEquals(VikunjaException.Kind.SignedOut, e.kind)
        }
        val state = rig.account.state.value as VikunjaAccount.State.SignedOut
        assertEquals(rig.address, state.server)
        assertEquals(VikunjaAccount.SIGN_IN_AGAIN, state.line)
        assertNull(rig.account.session())
    }

    @Test
    fun anOlderServersJwtIsTradedEvenIfThePhonesClockSaysItIsOverAndTheServerDecides() {
        // The phone's clock may run fast: the server's answer, not the clock, ends the session.
        val old = rig.freshJwt()
        rig.signedIn(VikunjaSession(old, null))
        rig.now += 11 * 60_000
        val next = rig.freshJwt("next")
        server.enqueue(json("""{"token":"$next"}"""))
        val tokens = VikunjaTokens(rig.account, rig.api) { rig.now }
        assertEquals(next, runBlocking { tokens.current() }.second)

        rig.now += 11 * 60_000
        server.enqueue(json("""{"message":"expired"}""", 401))
        try {
            runBlocking { tokens.current() }
            fail("an ended JWT must not pass")
        } catch (e: VikunjaException) {
            assertEquals(VikunjaException.Kind.SignedOut, e.kind)
        }
        assertEquals(2, server.requestCount)
        assertEquals(VikunjaAccount.SIGN_IN_AGAIN, (rig.account.state.value as VikunjaAccount.State.SignedOut).line)
    }

    @Test
    fun aServerWithNoWayToRenewAsksToSignInAgain() {
        rig.signedIn(VikunjaSession(jwt(rig.now, rig.now + 3 * 86_400_000L), null))
        rig.now += 2 * 86_400_000L
        server.enqueue(json("""{"message":"Not Found"}""", 404))
        val tokens = VikunjaTokens(rig.account, rig.api) { rig.now }
        try {
            runBlocking { tokens.current() }
            fail("a renewal with nowhere to go must not pass")
        } catch (e: VikunjaException) {
            assertEquals(VikunjaException.Kind.SignedOut, e.kind)
        }
        assertEquals(VikunjaAccount.SIGN_IN_AGAIN, (rig.account.state.value as VikunjaAccount.State.SignedOut).line)
    }

    @Test
    fun aServerErrorDuringRenewalKeepsTheSessionAndUsesTheJwt() {
        val old = rig.freshJwt()
        rig.signedIn(VikunjaSession(old, "r1"))
        rig.now += 6 * 60_000
        server.enqueue(json("""{"message":"Internal error"}""", 500))
        val tokens = VikunjaTokens(rig.account, rig.api) { rig.now }
        assertEquals(old, runBlocking { tokens.current() }.second)
        assertEquals(VikunjaSession(old, "r1"), rig.account.session())
    }

    @Test
    fun aRenewalIsNeverSentTwiceEvenWhenTheServerAsksForARetry() {
        val old = rig.freshJwt()
        rig.signedIn(VikunjaSession(old, "r1"))
        rig.now += 6 * 60_000
        server.enqueue(json("", 503).addHeader("Retry-After", "0"))
        server.enqueue(json("""{"token":"${rig.freshJwt("next")}"}"""))
        val tokens = VikunjaTokens(rig.account, rig.api) { rig.now }
        assertEquals(old, runBlocking { tokens.current() }.second)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aRenewalSentIsKeptEvenWhenThePageThatAskedGoesMeanwhile() {
        val old = rig.freshJwt("old")
        rig.signedIn(VikunjaSession(old, "r1"))
        rig.now += 6 * 60_000
        val next = rig.freshJwt("next")
        // The server has spent r1 by the time its answer comes, which is held back.
        server.enqueue(
            json("""{"token":"$next"}""").addHeader("Set-Cookie", "vikunja_refresh_token=r2; Path=/api/v1/user/token/refresh")
                .setHeadersDelay(300, TimeUnit.MILLISECONDS),
        )
        val tokens = VikunjaTokens(rig.account, rig.api) { rig.now }
        runBlocking {
            val asker = launch(Dispatchers.Default) { tokens.current() }
            assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            asker.cancel()
            asker.join()
        }
        assertEquals(VikunjaSession(next, "r2"), rig.account.session())

        rig.now += 6 * 60_000
        server.enqueue(json("""{"token":"${rig.freshJwt("third")}"}""").addHeader("Set-Cookie", "vikunja_refresh_token=r3; Path=/api/v1/user/token/refresh"))
        runBlocking { tokens.current() }
        assertEquals("vikunja_refresh_token=r2", server.takeRequest().getHeader("Cookie"))
    }

    @Test
    fun outOfReachTheJwtServesWhileItLastsAndTheSessionIsKept() {
        val old = rig.freshJwt()
        rig.signedIn(VikunjaSession(old, "r1"))
        rig.now += 6 * 60_000
        server.enqueue(json("").setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        val tokens = VikunjaTokens(rig.account, rig.api) { rig.now }
        assertEquals(old, runBlocking { tokens.current() }.second)
        assertEquals(VikunjaSession(old, "r1"), rig.account.session())
    }

    @Test
    fun aCallTurnedDownIsRenewedOnceAndMadeAgain() {
        val old = rig.freshJwt("old")
        rig.signedIn(VikunjaSession(old, "r1"))
        val next = rig.freshJwt("next")
        server.enqueue(json("""{"message":"invalid"}""", 401))
        server.enqueue(json("""{"token":"$next"}""").addHeader("Set-Cookie", "vikunja_refresh_token=r2; Path=/api/v1/user/token/refresh"))
        server.enqueue(json(user))
        server.enqueue(json("[]"))
        server.enqueue(json("[]"))
        runBlocking { rig.vikunja.todo.refresh(manual = true) }
        assertEquals("Bearer $old", server.takeRequest().getHeader("Authorization"))
        assertEquals("/api/v1/user/token/refresh", server.takeRequest().requestUrl!!.encodedPath)
        assertEquals("Bearer $next", server.takeRequest().getHeader("Authorization"))
        assertNull(rig.vikunja.todo.line.value)
    }

    @Test
    fun aSessionTheKeyStoreCanNoLongerOpenAsksToSignInAgain() {
        rig.signedIn(VikunjaSession(rig.freshJwt(), "r1"))
        // The same stored account under a key store that was reset.
        val reset = VikunjaAccount(rig.values, InstallBox())
        val tokens = VikunjaTokens(reset, rig.api) { rig.now }
        try {
            runBlocking { tokens.current() }
            fail("a session that cannot be opened must not pass")
        } catch (e: VikunjaException) {
            assertEquals(VikunjaException.Kind.SignedOut, e.kind)
        }
        assertEquals(VikunjaAccount.State.SignedOut(rig.address, VikunjaAccount.SIGN_IN_AGAIN), reset.state.value)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun signingOutEndsTheSessionAtTheServerAndForgetsEverything() {
        val issued = rig.freshJwt()
        rig.signedIn(VikunjaSession(issued, "r1"))
        rig.cache.write("tasks.json", "{}")
        server.enqueue(json("""{"message":"Successfully logged out."}"""))
        runBlocking { rig.vikunja.signOut() }
        val logout = server.takeRequest()
        assertEquals("/api/v1/user/logout", logout.requestUrl!!.encodedPath)
        assertEquals("Bearer $issued", logout.getHeader("Authorization"))
        assertEquals(VikunjaAccount.State.SignedOut(), rig.account.state.value)
        assertTrue(rig.values.map.isEmpty())
        assertTrue(rig.cache.map.isEmpty())
    }

    @Test
    fun signingOutWithAJwtDueForRenewalRenewsItFirstSoTheServerEndsTheSession() {
        rig.signedIn(VikunjaSession(rig.freshJwt("old"), "r1"))
        rig.now += 11 * 60_000
        val next = rig.freshJwt("next")
        server.enqueue(json("""{"token":"$next"}""").addHeader("Set-Cookie", "vikunja_refresh_token=r2; Path=/api/v1/user/token/refresh"))
        server.enqueue(json("""{"message":"Successfully logged out."}"""))
        runBlocking { rig.vikunja.signOut() }
        assertEquals("vikunja_refresh_token=r1", server.takeRequest().getHeader("Cookie"))
        val logout = server.takeRequest()
        assertEquals("/api/v1/user/logout", logout.requestUrl!!.encodedPath)
        assertEquals("Bearer $next", logout.getHeader("Authorization"))
        // Nothing renewed is kept.
        assertTrue(rig.values.map.isEmpty())
    }

    @Test
    fun signingOutDuringARenewalWaitsForItAndEndsTheRenewedSession() {
        rig.signedIn(VikunjaSession(rig.freshJwt("old"), "r1"))
        rig.now += 11 * 60_000
        val next = rig.freshJwt("next")
        val refreshes = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.requestUrl!!.encodedPath) {
                "/api/v1/user/token/refresh" -> {
                    refreshes.incrementAndGet()
                    json("""{"token":"$next"}""").addHeader("Set-Cookie", "vikunja_refresh_token=r2; Path=/api/v1/user/token/refresh").setHeadersDelay(300, TimeUnit.MILLISECONDS)
                }
                "/api/v1/user/logout" -> json("""{"message":"Successfully logged out."}""")
                else -> json("""{"message":"Internal error"}""", 500)
            }
        }
        runBlocking {
            // A read starts the renewal; sign-out comes while its answer is on the way.
            val reading = launch(Dispatchers.IO) { rig.vikunja.todo.refresh(manual = true) }
            while (refreshes.get() == 0) delay(10)
            rig.vikunja.signOut()
            reading.join()
        }
        assertEquals(1, refreshes.get())
        val logout = generateSequence { server.takeRequest(1, TimeUnit.SECONDS) }.first { it.requestUrl!!.encodedPath == "/api/v1/user/logout" }
        assertEquals("Bearer $next", logout.getHeader("Authorization"))
        assertTrue(rig.values.map.isEmpty())
    }

    @Test
    fun aSignInThroughAProviderThatVikunjaAsksATwoFactorCodeForSaysSo() {
        server.enqueue(json("""{"code":1017,"message":"Invalid totp passcode."}""", 412))
        val line = runBlocking { rig.vikunja.signInWithCode(found(), provider, "c", "r") }
        assertTrue(line!!.contains("two-factor"))
        assertTrue(rig.account.state.value is VikunjaAccount.State.SignedOut)
    }
}
