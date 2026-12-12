package io.github.xerootg.gemstone.automation

import io.github.xerootg.gemstone.automation.webhooks.WebHook
import io.github.xerootg.gemstone.automation.webhooks.WebHookActions
import io.github.xerootg.gemstone.automation.webhooks.WebHookForm
import io.github.xerootg.gemstone.automation.webhooks.WebHookStore
import io.github.xerootg.gemstone.automation.webhooks.formProblem
import io.github.xerootg.gemstone.automation.webhooks.hookAddress
import io.github.xerootg.gemstone.automation.webhooks.hookIsPlain
import io.github.xerootg.gemstone.sources.redirectFollowable
import io.github.xerootg.gemstone.automation.webhooks.shownAddress
import io.github.xerootg.gemstone.sources.KeyValues
import io.github.xerootg.gemstone.sources.SecretBox
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.util.concurrent.TimeUnit

class WebHookTest {
    private class MapValues : KeyValues {
        val map = HashMap<String, String>()
        override fun get(key: String) = map[key]
        override fun put(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    /** Stands in for the key store: reversible, and visibly not the plain text. */
    private class FakeBox : SecretBox {
        override fun seal(plain: String) = "sealed:" + java.util.Base64.getEncoder().encodeToString(plain.reversed().toByteArray())
        override fun open(sealed: String) = sealed.removePrefix("sealed:").takeIf { it != sealed }?.let { String(java.util.Base64.getDecoder().decode(it)).reversed() }
    }

    private lateinit var server: MockWebServer
    private lateinit var other: MockWebServer
    private val http = ActionHttp(OkHttpClient.Builder().callTimeout(3, TimeUnit.SECONDS).build())
    private val values = MapValues()
    private val store = WebHookStore(values, FakeBox())
    private val hooks = WebHookActions(store, http.send, http.time)

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
        other = MockWebServer().apply { start() }
    }

    @After
    fun stop() {
        server.shutdown()
        other.shutdown()
    }

    private fun fire(hook: WebHook): Fired {
        val kept = store.add(hook)
        val action = runBlocking { hooks.actions() as Listing.Listed }.actions.first { it.key == kept.id }
        val request = when (val decided = tap(action)) {
            is Tap.Fire -> decided.request
            is Confirmation -> afterHold(decided, null)
            is Tap.Wait -> error("blocked")
        }
        return runBlocking { hooks.fire(request) }
    }

    private fun fireWith(provider: WebHookActions, hook: WebHook): Fired {
        val kept = store.add(hook)
        val action = runBlocking { provider.actions() as Listing.Listed }.actions.first { it.key == kept.id }
        return runBlocking { provider.fire((tap(action) as Tap.Fire).request) }
    }

    @Test
    fun withNoNetworkAHookIsNotTried() {
        val offline = WebHookActions(store, http.send, http.time, { NetNow(any = false, wifi = null, key = "none") })
        assertEquals(Fired.Failed(NO_NETWORK), fireWith(offline, WebHook("", "lights", server.url("/a").toString())))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun aHookThatGetsNoAnswerEndsWithinItsLimitAndIsSentOnce() {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val bounded = WebHookActions(store, http.send, http.time, limitMillis = 700)
        val started = System.nanoTime()
        val result = fireWith(bounded, WebHook("", "lights", server.url("/a").toString())) as Fired.Failed
        val took = (System.nanoTime() - started) / 1_000_000
        assertTrue(result.line, result.line.startsWith("may or may not have arrived"))
        assertTrue("took $took ms", took < 2000)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aGetArrivesAsDefined() {
        server.enqueue(MockResponse().setResponseCode(204))
        val result = fire(WebHook("", "lights", server.url("/hook/abc?key=s3cret").toString(), headers = "X-Token: one\nAccept: text/plain"))
        assertEquals(Fired.Done("done: 204 no content"), result)
        val got = server.takeRequest()
        assertEquals("GET", got.method)
        assertEquals("/hook/abc?key=s3cret", got.path)
        assertEquals("one", got.getHeader("X-Token"))
        assertEquals("text/plain", got.getHeader("Accept"))
        assertEquals(0L, got.bodySize)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aPostArrivesWithItsBodyAndHeaders() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("a body that is never read"))
        val result = fire(
            WebHook("", "garage", server.url("/api/garage").toString(), WebHook.POST, """{"door":"open"}""", "Authorization: Bearer abc\nX-Extra: 2", guarded = true),
        )
        assertEquals(Fired.Done("done: 200 ok"), result)
        val got = server.takeRequest()
        assertEquals("POST", got.method)
        assertEquals("/api/garage", got.path)
        assertEquals("""{"door":"open"}""", got.body.readUtf8())
        assertEquals("Bearer abc", got.getHeader("Authorization"))
        assertEquals("2", got.getHeader("X-Extra"))
        assertEquals("application/json; charset=utf-8", got.getHeader("Content-Type"))
    }

    @Test
    fun aContentTypeInTheHeadersIsTheOneSent() {
        server.enqueue(MockResponse())
        fire(WebHook("", "form", server.url("/f").toString(), WebHook.POST, "a=1", "Content-Type: application/x-www-form-urlencoded"))
        assertEquals("application/x-www-form-urlencoded", server.takeRequest().getHeader("Content-Type"))
    }

    @Test
    fun aRedirectToAnotherHostIsNotFollowed() {
        // Another port of this machine, by its number rather than its name, stands in for another host.
        val elsewhere = other.url("/steal").newBuilder().host(InetAddress.getLoopbackAddress().hostAddress!!).build()
        val start = server.url("/start").newBuilder().host("localhost").build()
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", elsewhere.toString()))
        val result = fire(WebHook("", "x", start.toString(), headers = "Authorization: Bearer abc"))
        assertEquals(Fired.Failed(fireLine(Failure.Redirected, 302)), result)
        assertEquals(1, server.requestCount)
        assertEquals(0, other.requestCount)
    }

    @Test
    fun aRedirectOnTheSameHostIsFollowed() {
        server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", "/moved"))
        server.enqueue(MockResponse().setResponseCode(200))
        val result = fire(WebHook("", "x", server.url("/start").toString(), WebHook.POST, "hi"))
        assertEquals(Fired.Done("done: 200 ok"), result)
        server.takeRequest()
        val moved = server.takeRequest()
        assertEquals("/moved", moved.path)
        assertEquals("POST", moved.method)
        assertEquals("hi", moved.body.readUtf8())
    }

    @Test
    fun aFailureIsSentOnceAndNamed() {
        server.enqueue(MockResponse().setResponseCode(500))
        assertEquals(Fired.Failed("the server failed: 500 server error"), fire(WebHook("", "x", server.url("/a").toString(), WebHook.POST, "{}")))
        Thread.sleep(200)
        assertEquals(1, server.requestCount)
        server.enqueue(MockResponse().setResponseCode(403))
        assertEquals(Fired.Failed("refused: 403 forbidden"), fire(WebHook("", "y", server.url("/b").toString())))
        Thread.sleep(200)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun aDroppedConnectionIsNotRetried() {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        server.enqueue(MockResponse().setResponseCode(200))
        val result = fire(WebHook("", "x", server.url("/a").toString(), WebHook.POST, "{}")) as Fired.Failed
        // The request arrived before the connection dropped, so the row must not say it never left.
        assertEquals(fireLine(Failure.Dropped, null), result.line)
        assertTrue(result.line.startsWith("may or may not have arrived"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aGetAfterTheServerClosedTheConnectionIsSent() {
        // A server closing an idle connection between taps must not make the next tap fail unsent.
        server.enqueue(MockResponse().setResponseCode(200).setSocketPolicy(SocketPolicy.DISCONNECT_AT_END))
        server.enqueue(MockResponse().setResponseCode(200))
        val hook = store.add(WebHook("", "x", server.url("/a").toString()))
        val action = runBlocking { hooks.actions() as Listing.Listed }.actions.first { it.key == hook.id }
        val request = (tap(action) as Tap.Fire).request
        assertEquals(Fired.Done("done: 200 ok"), runBlocking { hooks.fire(request) })
        assertEquals(Fired.Done("done: 200 ok"), runBlocking { hooks.fire(request) })
        assertEquals(2, server.requestCount)
    }

    @Test
    fun aHookMadeGuardedAfterTheTapIsNotSentWithoutTheConfirmation() {
        val hook = store.add(WebHook("", "x", server.url("/a").toString()))
        val action = runBlocking { hooks.actions() as Listing.Listed }.actions.first { it.key == hook.id }
        val request = (tap(action) as Tap.Fire).request
        store.edit(hook.copy(guarded = true))
        assertEquals(Fired.Failed(WebHookActions.NOW_GUARDED), runBlocking { hooks.fire(request) })
        assertEquals(0, server.requestCount)
    }

    @Test
    fun plainHttpMovingToHttpsOnTheSameHostIsFollowed() {
        val from = "http://hooks.example/a".toHttpUrl()
        assertTrue(redirectFollowable(from, "https://hooks.example/a".toHttpUrl()))
        assertFalse(redirectFollowable("https://hooks.example/a".toHttpUrl(), "http://hooks.example/a".toHttpUrl()))
        assertFalse(redirectFollowable(from, "https://other.example/a".toHttpUrl()))
        assertFalse(redirectFollowable("http://hooks.example:8080/a".toHttpUrl(), "https://hooks.example/a".toHttpUrl()))
        assertFalse(redirectFollowable(from, "http://hooks.example:8080/a".toHttpUrl()))
        assertTrue(redirectFollowable("http://hooks.example:8080/a".toHttpUrl(), "http://hooks.example:8080/b".toHttpUrl()))
    }

    @Test
    fun anAddressWithAnotherAddressInItsQueryIsAccepted() {
        assertEquals("https://example.com/hook?next=http://x", hookAddress("example.com/hook?next=http://x").toString())
        assertNull(hookAddress("ftp://example.com/hook"))
    }

    @Test
    fun aTimeoutSaysItMayHaveArrived() {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val result = fire(WebHook("", "x", server.url("/a").toString()))
        assertEquals(Fired.Failed("may or may not have arrived: timed out"), result)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun anUnreachableAddressSaysSo() {
        val address = server.url("/a").toString()
        server.shutdown()
        val result = fire(WebHook("", "x", address)) as Fired.Failed
        assertTrue(result.line.startsWith("cannot be reached"))
    }

    @Test
    fun aStoredHookCannotBeReadBackInPlainText() {
        store.add(WebHook("", "front lights", "https://hooks.example.org/t/s3cret-path?key=k3y", WebHook.POST, "body-secret", "Authorization: Bearer t0ken"))
        val kept = values.map.values.joinToString()
        for (secret in listOf("s3cret-path", "k3y", "body-secret", "t0ken", "hooks.example.org", "front lights")) {
            assertFalse(secret, kept.contains(secret))
        }
        // A fresh store with the same seal reads it back; nothing else can.
        val again = WebHookStore(values, FakeBox()).apply { load() }
        assertEquals("body-secret", again.hooks.value!!.single().body)
        assertFalse(again.hooks.value!!.single().toString().contains("s3cret"))
    }

    @Test
    fun aSealThatCannotBeOpenedIsToldApartAndNotWrittenOver() {
        values.map[WebHookStore.KEY] = "sealed:not-base64!"
        val store = WebHookStore(values, FakeBox()).apply { load() }
        assertEquals(emptyList<WebHook>(), store.hooks.value)
        assertTrue(store.unreadable.value)
        // Nothing is written over it without the owner's word.
        assertThrows(IllegalStateException::class.java) { store.add(WebHook("", "a", "https://a.example.org")) }
        assertEquals("sealed:not-base64!", values.map[WebHookStore.KEY])
        store.startOver()
        assertFalse(store.unreadable.value)
        store.add(WebHook("", "a", "https://a.example.org"))
        assertEquals(listOf("a"), WebHookStore(values, FakeBox()).apply { load() }.hooks.value!!.map { it.name })
        // No list kept at all is simply none.
        val none = WebHookStore(MapValues(), FakeBox()).apply { load() }
        assertFalse(none.unreadable.value)
    }

    @Test
    fun anAnswerAskingForItAgainIsNotResent() {
        server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "0"))
        server.enqueue(MockResponse().setResponseCode(200))
        val result = fire(WebHook("", "x", server.url("/a").toString(), WebHook.POST, "{}"))
        assertEquals(Fired.Failed("the server failed: 503 unavailable"), result)
        Thread.sleep(200)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aSecondAttemptWithinOneCallNeverGoesOut() {
        // Whatever OkHttp might decide, the action client reaches the network once per call.
        val again = http.send.newBuilder().addInterceptor { chain ->
            val first = chain.proceed(chain.request())
            first.close()
            chain.proceed(chain.request())
        }.build()
        server.enqueue(MockResponse())
        server.enqueue(MockResponse())
        val error = runCatching { again.newCall(okhttp3.Request.Builder().url(server.url("/a")).build()).execute() }.exceptionOrNull()
        assertTrue(error is SentOnce)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aRedirectToAnotherPortIsNotFollowed() {
        val start = server.url("/start")
        server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", other.url("/steal").newBuilder().host(start.host).build().toString()))
        val result = fire(WebHook("", "x", start.toString(), headers = "Authorization: Bearer abc"))
        assertEquals(Fired.Failed(fireLine(Failure.Redirected, 307)), result)
        assertEquals(0, other.requestCount)
    }

    @Test
    fun theStoreKeepsTheOwnersOrder() {
        val a = store.add(WebHook("", "a", "https://a.example.org"))
        val b = store.add(WebHook("", "b", "https://b.example.org"))
        store.move(b.id, -1)
        assertEquals(listOf("b", "a"), store.hooks.value!!.map { it.name })
        store.edit(a.copy(name = "c"))
        store.remove(b.id)
        assertEquals(listOf("c"), WebHookStore(values, FakeBox()).apply { load() }.hooks.value!!.map { it.name })
    }

    @Test
    fun addressesAreShownWithEverythingAfterTheHostHidden() {
        assertEquals("hooks.example.org/…", shownAddress("https://hooks.example.org/t/s3cret"))
        assertEquals("hooks.example.org/…", shownAddress("https://hooks.example.org/?key=1"))
        assertEquals("hooks.example.org", shownAddress("https://user:pw@hooks.example.org/"))
        assertEquals("hub.example.org:8123/…", shownAddress("http://hub.example.org:8123/api"))
        assertTrue(hookIsPlain("http://example.org"))
        assertFalse(hookIsPlain("example.org"))
    }

    @Test
    fun theFormSaysWhatIsWrong() {
        assertEquals(WebHookForm.NO_NAME, formProblem(" ", "https://x.org", ""))
        assertEquals(WebHookForm.BAD_ADDRESS, formProblem("a", "ftp://x.org", ""))
        assertEquals(WebHookForm.BAD_ADDRESS, formProblem("a", "not an address", ""))
        assertEquals(WebHookForm.badHeader(2), formProblem("a", "https://x.org", "A: 1\nno colon here"))
        assertNull(formProblem("a", "https://x.org", "A: 1\n\nB: two"))
    }

    @Test
    fun onlyAddressesOfPrivateNetworksGoThroughTheWifi() {
        listOf("10.0.0.2", "172.16.4.1", "172.31.255.255", "192.168.1.20", "[fd00::1]", "fe80::1", "fc12:3456::1", "[febf::1]").forEach { assertTrue(it, privateAddress(it)) }
        listOf("172.32.0.1", "192.169.0.1", "8.8.8.8", "127.0.0.1", "example.org", "10.example.org", "[2001:db8::1]", "300.1.1.1", "fc::1", "[fd::1]", "fe8::1", "::1", "fec0::1").forEach { assertFalse(it, privateAddress(it)) }
    }
}
