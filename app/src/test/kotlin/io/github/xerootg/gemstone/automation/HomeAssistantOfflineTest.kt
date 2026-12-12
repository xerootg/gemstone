package io.github.xerootg.gemstone.automation

import io.github.xerootg.gemstone.automation.homeassistant.Attempt
import io.github.xerootg.gemstone.automation.homeassistant.HaAddresses
import io.github.xerootg.gemstone.automation.homeassistant.HaCache
import io.github.xerootg.gemstone.automation.homeassistant.HaClient
import io.github.xerootg.gemstone.automation.homeassistant.HaRouter
import io.github.xerootg.gemstone.automation.homeassistant.HaSignIn
import io.github.xerootg.gemstone.automation.homeassistant.HaSignInResult
import io.github.xerootg.gemstone.automation.homeassistant.HomeAssistantActions
import io.github.xerootg.gemstone.automation.homeassistant.LastWay
import io.github.xerootg.gemstone.automation.homeassistant.Way
import io.github.xerootg.gemstone.automation.homeassistant.attemptsOn
import io.github.xerootg.gemstone.sources.feeds.Blobs
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.concurrent.TimeUnit

/**
 * Home Assistant without the internet: two local mock servers stand for the home network address
 * and the outside one, and the phone's networks are a fixed answer. No real server is called and
 * nothing real is locked.
 */
class HomeAssistantOfflineTest {
    private class MapBlobs : Blobs {
        val map = HashMap<String, String>()
        override fun read(name: String) = map[name]
        override fun has(name: String) = name in map
        override fun write(name: String, text: String?) {
            if (text == null) map.remove(name) else map[name] = text
        }
    }

    /** One mock server that answers as Home Assistant, or stalls, or hangs up, as a test sets it. */
    private class Ha {
        val server = MockWebServer()
        val seen: MutableList<RecordedRequest> = Collections.synchronizedList(ArrayList())

        @Volatile var policy: SocketPolicy? = null

        init {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    seen += request
                    policy?.let { return MockResponse().setSocketPolicy(it) }
                    if (request.getHeader("Authorization") != "Bearer token") return MockResponse().setResponseCode(401)
                    val path = request.path.orEmpty()
                    return when {
                        path == "/api/" -> MockResponse().setBody("""{"message":"API running."}""")
                        path == "/api/config" -> MockResponse().setBody("""{"location_name":"Home"}""")
                        path == "/api/states" -> MockResponse().setBody("[$LOCK]")
                        path == "/api/states/lock.front_door" -> MockResponse().setBody(LOCK)
                        path.startsWith("/api/services/") -> MockResponse().setBody("[]")
                        path.startsWith("/api/states/") -> MockResponse().setResponseCode(404).setBody("""{"message":"Entity not found."}""")
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            server.start()
        }

        fun posts() = seen.count { it.method == "POST" }
    }

    private lateinit var home: Ha
    private lateinit var outside: Ha
    private val http = ActionHttp(OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build())

    @Volatile private var net = NetNow(any = true, wifi = WifiNow(internet = true, name = null, binding = null), key = "wifi")

    @Before
    fun start() {
        home = Ha()
        outside = Ha()
    }

    @After
    fun stop() {
        runCatching { home.server.shutdown() }
        runCatching { outside.server.shutdown() }
    }

    private fun addresses() = HaAddresses(outside.server.url("/"), home.server.url("/"))

    private fun route() = HaRouter(addresses(), { net })

    private fun client(route: HaRouter) = HaClient(http.read, http.send, route, "token")

    private fun ha(route: HaRouter = route(), cache: HaCache? = null, now: () -> Long = { 0L }) =
        HomeAssistantActions("ha-1", "https://outside.example/", client(route), stepMillis = 10, followMillis = 500, clock = now, cache = cache)

    private fun lockRequest(ha: HomeAssistantActions): FireRequest {
        runBlocking { ha.refresh() }
        val lock = ha.actionOf(ha.view.value.entities!!.single())
        // Locked: unlocking goes through the confirmation and its hold.
        return afterHold(tap(lock) as Confirmation, null)
    }

    // The routing rule on its own.

    private val outsideUrl = "https://outside.example/".toHttpUrl()
    private val homeUrl = "http://192.0.2.10:8123/".toHttpUrl()

    @Test
    fun bothAddressesAreTriedAndOnlyTheOutsideOneWithoutAHomeAddress() {
        assertEquals(listOf(Way.HOME, Way.OUTSIDE), attemptsOn(HaAddresses(outsideUrl, homeUrl), net).map(Attempt::way))
        assertEquals(listOf(Way.OUTSIDE), attemptsOn(HaAddresses(outsideUrl), net).map(Attempt::way))
    }

    @Test
    fun anOutsideAddressAlsoGivenAsHomeIsStillAskedThroughTheWifi() {
        val same = HaAddresses(homeUrl, homeUrl)
        // On Wi-Fi: once through it, and once the phone's default way, which may not reach it.
        assertEquals(listOf(true, false), attemptsOn(same, net).map(Attempt::throughWifi))
        // With no Wi-Fi both would go the same way, so it is asked once.
        assertEquals(listOf(Way.OUTSIDE), attemptsOn(same, NetNow(any = true, wifi = null, key = "mobile")).map(Attempt::way))
    }

    @Test
    fun aConfigWithoutTheHomesNameDoesNotWin() {
        // Outside, a proxy answers the config at once with some other JSON object; home is slower.
        outside.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/api/" -> MockResponse().setBody("""{"message":"API running."}""")
                else -> MockResponse().setBody("""{"error":"bad gateway"}""")
            }
        }
        slowHa(home, 300)
        home.server.dispatcher.let { slow ->
            home.server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (request.path == "/api/config") MockResponse().setBody("""{"location_name":"Home"}""").setHeadersDelay(300, TimeUnit.MILLISECONDS) else slow.dispatch(request)
            }
        }
        assertEquals("Home", runBlocking { client(route()).check() })
    }

    @Test
    fun anEntityWithoutAStateDoesNotWin() {
        // Outside, something answers at once with entities that have no state; home is slower.
        outside.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/api/states" -> MockResponse().setBody("""[{"entity_id":"lock.front_door"}]""")
                else -> MockResponse().setBody("""{"entity_id":"lock.front_door"}""")
            }
        }
        slowHa(home, 300)
        val client = client(route())
        assertEquals("locked", runBlocking { client.states() }.single().state)
        assertEquals("locked", runBlocking { client.state("lock.front_door") }.state)
    }

    @Test
    fun anEmptyStateIsStillAState() {
        // Some integrations report an empty state; the read is Home Assistant's all the same.
        val other = """{"entity_id":"sensor.status","state":"","attributes":{}}"""
        slowHa(home, 0)
        home.server.dispatcher.let { slow ->
            home.server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (request.path == "/api/states") MockResponse().setBody("[$LOCK,$other]") else slow.dispatch(request)
            }
        }
        outside.server.shutdown()
        assertEquals(listOf("locked", ""), runBlocking { client(route()).states() }.map { it.state })
    }

    @Test
    fun withNoNetworkAtAllNothingIsTried() {
        assertTrue(attemptsOn(HaAddresses(outsideUrl, homeUrl), NetNow(any = false, wifi = null, key = "none")).isEmpty())
    }

    @Test
    fun theHomeAddressAlwaysGoesThroughTheWifi() {
        val addresses = HaAddresses(outsideUrl, homeUrl)
        fun check(now: NetNow) {
            val attempts = attemptsOn(addresses, now)
            assertTrue(attempts.single { it.way == Way.HOME }.throughWifi)
            assertFalse(attempts.single { it.way == Way.OUTSIDE }.throughWifi)
        }
        // Wi-Fi without internet, where Android sends everything else over mobile data.
        check(NetNow(any = true, wifi = WifiNow(internet = false, name = null, binding = null), key = "wifi"))
        // Wi-Fi Android still counts as online, as just after the home's internet went down.
        check(net)
        // A VPN as the default network over a Wi-Fi with internet: the tunnel dies with the
        // home's internet, so the home address must not follow it.
        check(NetNow(any = true, wifi = WifiNow(internet = true, name = null, binding = null), key = "vpn/wifi/true"))
        // On mobile data only there is no Wi-Fi to bind to.
        assertFalse(attemptsOn(addresses, NetNow(any = true, wifi = null, key = "cell")).any { it.throughWifi })
    }

    @Test
    fun namedHomeWifiLimitsTheHomeAddressOnlyWhenTheNameCanBeRead() {
        val addresses = HaAddresses(outsideUrl, homeUrl, listOf("home"))
        fun ways(wifi: WifiNow?) = attemptsOn(addresses, NetNow(true, wifi, "k")).map(Attempt::way)
        assertEquals(listOf(Way.HOME, Way.OUTSIDE), ways(WifiNow(true, "home", null)))
        assertEquals(listOf(Way.OUTSIDE), ways(WifiNow(true, "cafe", null)))
        // A name typed in another case still finds the home network.
        assertEquals(listOf(Way.HOME, Way.OUTSIDE), ways(WifiNow(true, "Home", null)))
        // A network whose name has spaces around it matches the name as kept, without them.
        assertEquals(listOf(Way.HOME, Way.OUTSIDE), ways(WifiNow(true, " home ", null)))
        // No location access, so the name is not known: tried anyway.
        assertEquals(listOf(Way.HOME, Way.OUTSIDE), ways(WifiNow(true, null, null)))
        // On mobile data only.
        assertEquals(listOf(Way.OUTSIDE), ways(null))
    }

    // Against servers.

    private fun took(block: () -> Unit): Long {
        val started = System.nanoTime()
        block()
        return (System.nanoTime() - started) / 1_000_000
    }

    // Answers as Home Assistant, but only after [delay] ms; [posts] says what a service call gets.
    private fun slowHa(ha: Ha, delay: Long, posts: MockResponse = MockResponse().setBody("[]")) {
        ha.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                ha.seen += request
                val path = request.path.orEmpty()
                val answer = when {
                    request.method == "POST" -> return posts
                    path == "/api/" -> MockResponse().setBody("""{"message":"API running."}""")
                    path == "/api/states" -> MockResponse().setBody("[$LOCK]")
                    else -> MockResponse().setBody(LOCK)
                }
                return answer.setHeadersDelay(delay, TimeUnit.MILLISECONDS)
            }
        }
    }

    // Every request answered with [status] and a page that is not Home Assistant's, as a proxy
    // in front of the outside address does while the home's internet is down.
    private fun proxyError(ha: Ha, status: Int) {
        ha.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                ha.seen += request
                return MockResponse().setResponseCode(status).setBody("<html>bad gateway</html>")
            }
        }
    }

    @Test
    fun aReadAsksBothAddressesAndHomeAssistantsAnswerWins() {
        val route = route()
        val states = runBlocking { client(route).states() }
        assertEquals("lock.front_door", states.single().entityId)
        // Each address is asked once at most, and the way that won is remembered.
        assertTrue(home.seen.size <= 1 && outside.seen.size <= 1)
        assertTrue(route.lastWay.value?.way != null)
        assertFalse(route.lastWay.value!!.failed)
    }

    @Test
    fun aStalledOutsideAddressNeverKeepsAReadFromHome() {
        outside.policy = SocketPolicy.NO_RESPONSE
        val route = route()
        val time = took { runBlocking { client(route).states() } }
        assertTrue("took $time ms", time < 1500)
        assertEquals(Way.HOME, route.lastWay.value?.way)
    }

    @Test
    fun anOutsideProxyErrorNeitherWinsNorEndsTheHomeRead() {
        // The proxy answers at once with 502; Home Assistant at home a moment later.
        proxyError(outside, 502)
        slowHa(home, 300)
        val route = route()
        assertEquals("lock.front_door", runBlocking { client(route).states() }.single().entityId)
        assertEquals(Way.HOME, route.lastWay.value?.way)
        // The same with 503, and through the read of one lock.
        proxyError(outside, 503)
        assertEquals("lock.front_door", runBlocking { client(route).state("lock.front_door") }.entityId)
        assertEquals(Way.HOME, route.lastWay.value?.way)
    }

    @Test
    fun aPageThatIsNotHomeAssistantsAnswerNeverWins() {
        // Something at the outside address says 200 with a page of its own.
        outside.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setBody("<html>sign in</html>")
        }
        slowHa(home, 300)
        val route = route()
        runBlocking { client(route).states() }
        assertEquals(Way.HOME, route.lastWay.value?.way)
    }

    @Test
    fun aRaceWonAtHomeEndsTheLosingCallAtOnce() {
        // Home answers a moment late; the outside sends its headers at once and then stalls in
        // the body. The win at home ends the outside call rather than waiting it out.
        slowHa(home, 300)
        outside.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setBody("[$LOCK]").throttleBody(1, 10, TimeUnit.SECONDS)
        }
        val route = route()
        val time = took { runBlocking { client(route).states() } }
        assertTrue("took $time ms", time < 1500)
        assertEquals(Way.HOME, route.lastWay.value?.way)
    }

    @Test
    fun aHomeBodyThatBreaksOffLeavesTheReadToTheOutside() {
        home.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setBody("[$LOCK]").setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
        }
        val route = route()
        runBlocking { client(route).states() }
        assertEquals(Way.OUTSIDE, route.lastWay.value?.way)
    }

    @Test
    fun aReadWhereNeitherAnswersEndsWithinItsLimitWithOneLine() {
        home.policy = SocketPolicy.NO_RESPONSE
        outside.policy = SocketPolicy.NO_RESPONSE
        val ha = ha()
        val time = took { runBlocking { ha.refresh() } }
        assertTrue("took $time ms", time < HaClient.READ_MS + 1000)
        assertEquals("the server did not answer in time", ha.view.value.problem)
        assertTrue(ha.lastWay.value!!.failed)
    }

    @Test
    fun whenNeitherAnswersAsHomeAssistantTheOutsideErrorIsSaid() {
        proxyError(outside, 502)
        home.server.shutdown()
        val route = route()
        val error = runCatching { runBlocking { client(route).states() } }.exceptionOrNull() as ActionException
        assertEquals(502, error.status)
        assertEquals(LastWay(Way.OUTSIDE, "wifi", failed = true), route.lastWay.value)
    }

    @Test
    fun anActionEndsWithinItsLimitAndIsSentNowhereWhenNeitherAnswers() {
        val ha = ha()
        val request = lockRequest(ha)
        // Neither address answers any more, the read before the call included.
        home.policy = SocketPolicy.NO_RESPONSE
        outside.policy = SocketPolicy.NO_RESPONSE
        var result: Fired? = null
        val time = took { result = runBlocking { ha.fire(request) } }
        assertTrue("took $time ms", time < HaClient.SEND_MS + 500)
        val line = (result as Fired.Failed).line
        assertTrue(line, line.startsWith("not sent"))
        assertEquals(0, home.posts() + outside.posts())
    }

    @Test
    fun anActionWithAStalledOutsideGoesHomeExactlyOnce() {
        val ha = ha()
        val request = lockRequest(ha)
        outside.policy = SocketPolicy.NO_RESPONSE
        var result: Fired? = null
        val time = took { result = runBlocking { ha.fire(request) } }
        assertTrue(result.toString(), result is Fired.Done)
        assertTrue("took $time ms", time < 2000)
        assertEquals(1, home.posts())
        assertEquals(0, outside.posts())
    }

    @Test
    fun anActionWithAnOutsideProxyErrorGoesHomeExactlyOnce() {
        val ha = ha()
        val request = lockRequest(ha)
        proxyError(outside, 502)
        slowHa(home, 300)
        val result = runBlocking { ha.fire(request) }
        assertTrue(result.toString(), result is Fired.Done)
        assertEquals(1, home.posts())
        assertEquals(0, outside.posts())
    }

    @Test
    fun anActionThatMayHaveArrivedIsNeverSentAgainOrElsewhere() {
        val ha = ha()
        val request = lockRequest(ha)
        // Reads answer at both, at home first; the call to home goes and stalls.
        slowHa(home, 0, posts = MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        slowHa(outside, 400)
        val result = runBlocking { ha.fire(request) } as Fired.Failed
        assertTrue(result.line, result.line.startsWith("may or may not have arrived"))
        assertEquals(1, home.posts())
        assertEquals(0, outside.posts())
    }

    // Away from home, some other device at the home address that answers every path with 404.
    private fun strangerAtHome() {
        home.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                home.seen += request
                return MockResponse().setResponseCode(404)
            }
        }
    }

    @Test
    fun aReadIsNotEndedByAnErrorFromTheHomeAddress() {
        strangerAtHome()
        val route = route()
        assertEquals("lock.front_door", runBlocking { client(route).state("lock.front_door") }.entityId)
        assertEquals(Way.OUTSIDE, route.lastWay.value?.way)
    }

    @Test
    fun aStrangersNotFoundNeverRemovesAKeptLock() {
        val ha = ha()
        runBlocking { ha.refresh() }
        // Outside down, a stranger at the home address says 404 to everything.
        strangerAtHome()
        outside.server.shutdown()
        runBlocking { ha.refreshLocks(listOf("lock.front_door")) }
        assertEquals("lock.front_door", ha.view.value.entities!!.single().entityId)
        assertTrue(ha.view.value.problem != null)
        // Nor is its 404 an entity gone when a lock is fired: nothing goes, and it says why.
        val request = afterHold(tap(ha.actionOf(ha.view.value.entities!!.single())) as Confirmation, null)
        val line = (runBlocking { ha.fire(request) } as Fired.Failed).line
        assertTrue(line, line.startsWith("not sent: "))
        assertEquals(0, home.posts())
    }

    @Test
    fun homeAssistantsOwnNotFoundRemovesTheLock() {
        val ha = ha()
        runBlocking { ha.refresh() }
        for (server in listOf(home, outside)) {
            server.server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) = MockResponse().setResponseCode(404).setBody("""{"message":"Entity not found."}""")
            }
        }
        runBlocking { ha.refreshLocks(listOf("lock.front_door")) }
        assertTrue(ha.view.value.entities!!.isEmpty())
    }

    @Test
    fun aStrangersNotFoundAtHomeIsNotSaidOverTheOutsideAddressFailingToAnswer() {
        val outsideDown = Attempt(Way.OUTSIDE, outsideUrl, throughWifi = false) to ActionException(Failure.TimedOut)
        val strangerNotFound = Attempt(Way.HOME, homeUrl, throughWifi = true) to ActionException(Failure.Gone, 404)
        val (way, said) = HaRouter.reported(listOf(strangerNotFound, outsideDown))
        assertEquals(Failure.TimedOut, said.failure)
        assertNull(way)
        // A refusal from home is still said over the outside address not answering.
        val refused = Attempt(Way.HOME, homeUrl, throughWifi = true) to ActionException(Failure.Refused, 401)
        assertEquals(Way.HOME to Failure.Refused, HaRouter.reported(listOf(outsideDown, refused)).let { it.first to it.second.failure })
    }

    @Test
    fun anActionWithAStrangerAtHomeGoesOutsideExactlyOnce() {
        strangerAtHome()
        val client = client(route())
        runBlocking {
            val to = client.reach(Deadline(2000))
            assertEquals(Way.OUTSIDE, to.attempt.way)
            client.call(to, "lock", "unlock", "lock.front_door", null, Deadline(HaClient.SEND_MS))
        }
        assertEquals(0, home.posts())
        assertEquals(1, outside.posts())
    }

    @Test
    fun aSlowLockIsWaitedForRatherThanCutShort() {
        val ha = ha()
        val request = lockRequest(ha)
        // The server answers a lock's call only once the lock has moved, which here takes 4 s.
        slowHa(home, 0, posts = MockResponse().setBody("[]").setHeadersDelay(4, TimeUnit.SECONDS))
        outside.policy = SocketPolicy.NO_RESPONSE
        val result = runBlocking { ha.fire(request) }
        assertTrue(result.toString(), result is Fired.Done)
        assertEquals(1, home.posts())
        assertEquals(0, outside.posts())
    }

    @Test
    fun anActionWithTheHomeAddressGoneGoesOutsideExactlyOnce() {
        val ha = ha()
        val request = lockRequest(ha)
        home.server.shutdown()
        assertTrue(runBlocking { ha.fire(request) } is Fired.Done)
        assertEquals(1, outside.posts())
    }

    @Test
    fun aFailedActionIsNotSentAgain() {
        val ha = ha()
        val request = lockRequest(ha)
        slowHa(home, 0, posts = MockResponse().setResponseCode(500))
        outside.policy = SocketPolicy.NO_RESPONSE
        val result = runBlocking { ha.fire(request).also { ha.afterFire(request, it) } }
        assertTrue(result is Fired.Failed)
        assertEquals(1, home.posts())
        assertEquals(0, outside.posts())
    }

    @Test
    fun withNoNetworkAnActionSaysSoAtOnceAndSendsNothing() {
        val ha = ha(route())
        val request = lockRequest(ha)
        home.seen.clear()
        outside.seen.clear()
        net = NetNow(any = false, wifi = null, key = "none")
        assertEquals(Fired.Failed(NO_NETWORK), runBlocking { ha.fire(request) })
        // The read before it asked both addresses and kept the first answer, so the other's
        // request may still land late; what the action itself would ask (the lock's own state,
        // then the call) must not be there.
        val asked = (home.seen + outside.seen).map { it.path.orEmpty() }
        assertTrue(asked.toString(), asked.none { it.startsWith("/api/states/") || it.startsWith("/api/services/") })
    }

    @Test
    fun aRequestThroughWifiWithoutInternetIsBoundToTheWifi() {
        // Stands for tying the request to the Wi-Fi network: marks what went through it.
        val wifi = Binding { builder -> builder.addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("X-Through", "wifi").build()) } }
        net = NetNow(any = true, wifi = WifiNow(internet = false, name = null, binding = wifi), key = "wifi")
        // Outside stalls, so home answers first and its request is always there to look at.
        outside.policy = SocketPolicy.NO_RESPONSE
        runBlocking { client(route()).states() }
        assertEquals("wifi", home.seen.single().getHeader("X-Through"))
        // The outside request, made beside it, goes the phone's default way.
        outside.seen.firstOrNull()?.let { assertNull(it.getHeader("X-Through")) }
        home.server.shutdown()
        outside.policy = null
        outside.seen.clear()
        runBlocking { client(route()).states() }
        // The stalled request from the first read may land late; it went the default way too.
        assertTrue(outside.seen.isNotEmpty() && outside.seen.all { it.getHeader("X-Through") == null })
    }

    @Test
    fun thePageShowsTheLastKnownLocksWithNoNetwork() {
        val blobs = MapBlobs()
        var now = 1_000_000L
        val first = ha(cache = HaCache(blobs, "https://outside.example/"), now = { now })
        // Outside stalls, so home answers this read and no late request of it reaches home after.
        outside.policy = SocketPolicy.NO_RESPONSE
        runBlocking { first.refresh() }
        // Only what a row needs is kept.
        assertTrue(blobs.map.values.single().contains("friendly_name"))
        assertFalse(blobs.map.values.single().contains("battery"))
        // The launcher starts again an hour later with no network at all.
        now += 3_600_000L
        net = NetNow(any = false, wifi = null, key = "none")
        home.seen.clear()
        val later = ha(cache = HaCache(blobs, "https://outside.example/"), now = { now })
        val lock = later.actionOf(later.view.value.entities!!.single())
        assertEquals("locked · last known 1 h ago", lock.state)
        runBlocking { later.refresh() }
        assertEquals(HomeAssistantActions.NO_NETWORK_READ, later.view.value.problem)
        assertEquals(1, later.view.value.entities!!.size)
        assertTrue(home.seen.isEmpty())
        // A copy kept for another server is never shown.
        assertNull(ha(cache = HaCache(blobs, "https://elsewhere.example/")).view.value.entities)
    }

    @Test
    fun aReplacedProviderNeverWritesOverTheActiveServersCopy() {
        val blobs = MapBlobs()
        val old = ha(cache = HaCache(blobs, "https://outside.example/"), now = { 1L })
        // Signed in again (a new token, say): a new provider for the same server is the active one.
        val active = ha(cache = HaCache(blobs, "https://outside.example/"), now = { 2L })
        runBlocking { active.refresh() }
        val kept = blobs.map.values.single()
        // A read of the old one that ends late keeps nothing, even before it is retired.
        runBlocking { old.refresh() }
        assertEquals(kept, blobs.map.values.single())
        // Nor once retired, nor after the active one is retired too.
        old.retire()
        runBlocking { old.refresh() }
        assertEquals(kept, blobs.map.values.single())
        active.retire()
        runBlocking { active.refresh() }
        assertEquals(kept, blobs.map.values.single())
    }

    @Test
    fun signingInWorksThroughTheHomeAddressWhileTheOutsideIsDown() {
        outside.server.shutdown()
        val done = runBlocking {
            HaSignIn.signIn(http.read, http.send, outside.server.url("/").toString(), "token", home.server.url("/").toString(), listOf("home"), { net })
        } as HaSignInResult.Done
        assertEquals(home.server.url("/"), done.addresses.home)
        assertEquals(listOf("home"), done.addresses.homeWifi)
        val refused = runBlocking {
            HaSignIn.signIn(http.read, http.send, outside.server.url("/").toString(), "other", home.server.url("/").toString())
        } as HaSignInResult.Refused
        assertEquals("the home network address: " + HaSignIn.WRONG_TOKEN, refused.line)
        val bad = runBlocking { HaSignIn.signIn(http.read, http.send, outside.server.url("/").toString(), "token", "not an address") }
        assertEquals(HaSignIn.BAD_HOME, (bad as HaSignInResult.Refused).line)
    }

    @Test
    fun wifiNamesAndAgesReadPlainly() {
        assertEquals("home", wifiName("\"home\""))
        // Names typed between commas are kept as they are compared: no spaces around them, each once.
        assertEquals(listOf("home", "cabin"), wifiNames(" home , cabin,, Home "))
        assertTrue(sameWifi(" Home ", "home"))
        assertFalse(sameWifi("home", "home 2"))
        assertNull(wifiName("<unknown ssid>"))
        assertNull(wifiName(null))
        assertEquals("just now", HomeAssistantActions.agoWords(59_000))
        assertEquals("2 days ago", HomeAssistantActions.agoWords(49 * 3_600_000L))
    }

    companion object {
        private const val LOCK = """{"entity_id":"lock.front_door","state":"locked","attributes":{"friendly_name":"Front door","battery":80}}"""
    }
}
