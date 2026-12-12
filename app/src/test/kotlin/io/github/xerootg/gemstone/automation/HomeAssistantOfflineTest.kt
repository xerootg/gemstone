package io.github.xerootg.gemstone.automation

import io.github.xerootg.gemstone.automation.homeassistant.Attempt
import io.github.xerootg.gemstone.automation.homeassistant.HaAddresses
import io.github.xerootg.gemstone.automation.homeassistant.HaCache
import io.github.xerootg.gemstone.automation.homeassistant.HaClient
import io.github.xerootg.gemstone.automation.homeassistant.HaRoute
import io.github.xerootg.gemstone.automation.homeassistant.HaSignIn
import io.github.xerootg.gemstone.automation.homeassistant.HaSignInResult
import io.github.xerootg.gemstone.automation.homeassistant.HomeAssistantActions
import io.github.xerootg.gemstone.automation.homeassistant.LastWay
import io.github.xerootg.gemstone.automation.homeassistant.Way
import io.github.xerootg.gemstone.automation.homeassistant.planRoute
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

    private fun route(homeCall: Long = 3000) = HaRoute(addresses(), { net }, homeConnect = 1500, homeCall = homeCall)

    private fun client(route: HaRoute) = HaClient(http.read, http.send, route, "token")

    private fun ha(route: HaRoute = route(), cache: HaCache? = null, now: () -> Long = { 0L }) =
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
    fun theHomeAddressIsTriedFirstThenTheOutsideOne() {
        val plan = planRoute(HaAddresses(outsideUrl, homeUrl), net, null)
        assertEquals(listOf(Way.HOME, Way.OUTSIDE), plan.attempts.map(Attempt::way))
        assertFalse(plan.race)
        // With no home address there is only the outside one.
        assertEquals(listOf(Way.OUTSIDE), planRoute(HaAddresses(outsideUrl), net, null).attempts.map(Attempt::way))
    }

    @Test
    fun afterEveryWayFailedReadsTryBothAtOnce() {
        val plan = planRoute(HaAddresses(outsideUrl, homeUrl), net, LastWay(Way.HOME, "wifi", failed = true))
        assertTrue(plan.race)
        assertEquals(listOf(Way.HOME, Way.OUTSIDE), plan.attempts.map(Attempt::way))
        // A failure on other networks is not this one's: home first, one at a time.
        val elsewhere = planRoute(HaAddresses(outsideUrl, homeUrl), net, LastWay(Way.HOME, "cellular", failed = true))
        assertFalse(elsewhere.race)
        assertEquals(Way.HOME, elsewhere.attempts.first().way)
    }

    @Test
    fun theOutsideAddressComesFirstOnlyWhileItWorkedOnTheSameNetworks() {
        val addresses = HaAddresses(outsideUrl, homeUrl)
        assertEquals(Way.OUTSIDE, planRoute(addresses, net, LastWay(Way.OUTSIDE, "wifi", failed = false)).attempts.first().way)
        // Somewhere else now (home, with its internet down): the home address first again.
        assertEquals(Way.HOME, planRoute(addresses, net.copy(key = "other"), LastWay(Way.OUTSIDE, "wifi", failed = false)).attempts.first().way)
    }

    @Test
    fun withNoNetworkAtAllNothingIsTried() {
        assertTrue(planRoute(HaAddresses(outsideUrl, homeUrl), NetNow(any = false, wifi = null, key = "none"), null).attempts.isEmpty())
    }

    @Test
    fun theHomeAddressAlwaysGoesThroughTheWifi() {
        val addresses = HaAddresses(outsideUrl, homeUrl)
        fun check(now: NetNow) {
            val attempts = planRoute(addresses, now, null).attempts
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
        assertFalse(planRoute(addresses, NetNow(any = true, wifi = null, key = "cell"), null).attempts.any { it.throughWifi })
    }

    @Test
    fun namedHomeWifiLimitsTheHomeAddressOnlyWhenTheNameCanBeRead() {
        val addresses = HaAddresses(outsideUrl, homeUrl, listOf("home"))
        fun ways(wifi: WifiNow?) = planRoute(addresses, NetNow(true, wifi, "k"), null).attempts.map(Attempt::way)
        assertEquals(listOf(Way.HOME, Way.OUTSIDE), ways(WifiNow(true, "home", null)))
        assertEquals(listOf(Way.OUTSIDE), ways(WifiNow(true, "cafe", null)))
        // A name typed in another case still finds the home network.
        assertEquals(listOf(Way.HOME, Way.OUTSIDE), ways(WifiNow(true, "Home", null)))
        // No location access, so the name is not known: tried anyway.
        assertEquals(listOf(Way.HOME, Way.OUTSIDE), ways(WifiNow(true, null, null)))
        // On mobile data only.
        assertEquals(listOf(Way.OUTSIDE), ways(null))
    }

    // Against servers.

    @Test
    fun aReadGoesToTheHomeAddressWhenItAnswers() {
        val states = runBlocking { client(route()).states() }
        assertEquals("lock.front_door", states.single().entityId)
        assertEquals(1, home.seen.size)
        assertTrue(outside.seen.isEmpty())
    }

    @Test
    fun aReadFallsBackToTheOutsideAddress() {
        home.server.shutdown()
        val route = route()
        runBlocking { client(route).states() }
        assertEquals(1, outside.seen.size)
        assertEquals(Way.OUTSIDE, route.lastWay.value?.way)
    }

    @Test
    fun aHomeAddressThatStallsGivesWayWithinItsShare() {
        home.policy = SocketPolicy.NO_RESPONSE
        val started = System.nanoTime()
        runBlocking { client(route(homeCall = 500)).states() }
        val took = (System.nanoTime() - started) / 1_000_000
        assertEquals(1, outside.seen.size)
        assertTrue("took $took ms", took < 2500)
    }

    @Test
    fun afterAFailureTheNextReadRacesBothAddresses() {
        home.policy = SocketPolicy.NO_RESPONSE
        outside.policy = SocketPolicy.DISCONNECT_AFTER_REQUEST
        val route = route(homeCall = 3000)
        val client = client(route)
        runCatching { runBlocking { client.states(Deadline(4000)) } }
        assertTrue(route.lastWay.value!!.failed)
        // The outside comes back while home still stalls: raced, it answers without waiting
        // the home address's share out first.
        outside.policy = null
        val started = System.nanoTime()
        runBlocking { client.states() }
        val took = (System.nanoTime() - started) / 1_000_000
        assertTrue("took $took ms", took < 2000)
        assertEquals(Way.OUTSIDE, route.lastWay.value?.way)
    }

    @Test
    fun aRaceWonAtHomeDoesNotWaitForAStalledOutsideBody() {
        home.policy = SocketPolicy.DISCONNECT_AFTER_REQUEST
        outside.policy = SocketPolicy.DISCONNECT_AFTER_REQUEST
        val route = route()
        val client = client(route)
        runCatching { runBlocking { client.states() } }
        assertTrue(route.lastWay.value!!.failed)
        // Raced next: home answers a moment late, the outside sends its headers at once and then
        // stalls in the body. The win at home ends the outside call rather than waiting it out.
        home.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setBody("[$LOCK]").setHeadersDelay(300, TimeUnit.MILLISECONDS)
        }
        outside.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setBody("[$LOCK]").throttleBody(1, 10, TimeUnit.SECONDS)
        }
        val started = System.nanoTime()
        runBlocking { client.states() }
        val took = (System.nanoTime() - started) / 1_000_000
        assertTrue("took $took ms", took < 2000)
        assertEquals(Way.HOME, route.lastWay.value?.way)
    }

    @Test
    fun aHomeBodyThatBreaksOffFallsBackToTheOutside() {
        home.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setBody("[$LOCK]").setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
        }
        val route = route()
        runBlocking { client(route).states() }
        assertEquals(1, outside.seen.size)
        assertEquals(Way.OUTSIDE, route.lastWay.value?.way)
    }

    @Test
    fun aReadNeverTakesLongerThanItsLimitAcrossBothAddresses() {
        home.policy = SocketPolicy.NO_RESPONSE
        outside.policy = SocketPolicy.NO_RESPONSE
        val started = System.nanoTime()
        val failed = runCatching { runBlocking { client(route(homeCall = 500)).states(Deadline(1500)) } }.exceptionOrNull()
        val took = (System.nanoTime() - started) / 1_000_000
        assertTrue(failed is ActionException)
        assertTrue("took $took ms", took < 3000)
    }

    @Test
    fun anActionEndsWithinItsLimitAndIsSentExactlyOnce() {
        val ha = ha(route(homeCall = 800))
        val request = lockRequest(ha)
        // Neither address answers any more, the read before the call included.
        home.policy = SocketPolicy.NO_RESPONSE
        outside.policy = SocketPolicy.NO_RESPONSE
        val started = System.nanoTime()
        val result = runBlocking { ha.fire(request) }
        val took = (System.nanoTime() - started) / 1_000_000
        assertTrue("took $took ms", took < HaClient.SEND_MS + 1000)
        assertTrue((result as Fired.Failed).line, result.line.startsWith("not sent"))
        assertEquals(0, home.posts() + outside.posts())
    }

    @Test
    fun anActionThatMayHaveArrivedAtHomeIsNotSentOutside() {
        val ha = ha(route(homeCall = 3000))
        val request = lockRequest(ha)
        // Reads answer at home, the call to it goes and stalls.
        home.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                home.seen += request
                return if (request.method == "POST") MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE) else MockResponse().setBody(LOCK)
            }
        }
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
    fun aReadMovesOnPastAnErrorFromTheHomeAddress() {
        strangerAtHome()
        val route = route()
        assertEquals("lock.front_door", runBlocking { client(route).state("lock.front_door") }.entityId)
        assertEquals(1, outside.seen.size)
        assertEquals(Way.OUTSIDE, route.lastWay.value?.way)
    }

    @Test
    fun theHomeServersErrorIsKeptWhenTheOutsideAddressFailsToo() {
        strangerAtHome()
        outside.server.shutdown()
        val error = runCatching { runBlocking { client(route()).state("lock.front_door") } }.exceptionOrNull() as ActionException
        assertEquals(404, error.status)
    }

    @Test
    fun anActionNeverMovesOnPastAnErrorFromTheHomeAddress() {
        strangerAtHome()
        runCatching { runBlocking { client(route()).call("lock", "unlock", "lock.front_door", null, Deadline(HaClient.SEND_MS)) } }
        assertEquals(1, home.posts())
        assertEquals(0, outside.posts())
    }

    @Test
    fun aSlowLockAtHomeIsWaitedForRatherThanCutShort() {
        val ha = ha(route(homeCall = 3000))
        val request = lockRequest(ha)
        // The server answers a lock's call only once the lock has moved, which here takes 4 s:
        // longer than a read at home may take, well inside the action's time.
        home.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                home.seen += request
                return if (request.method == "POST") MockResponse().setBody("[]").setHeadersDelay(4, TimeUnit.SECONDS) else MockResponse().setBody(LOCK)
            }
        }
        val result = runBlocking { ha.fire(request) }
        assertTrue(result.toString(), result is Fired.Done)
        assertEquals(1, home.posts())
        assertEquals(0, outside.posts())
    }

    @Test
    fun anActionThatNeverLeftGoesToTheOtherAddressOnce() {
        // No connection to the home server at all: the call never left it.
        home.server.shutdown()
        runBlocking { client(route()).call("lock", "unlock", "lock.front_door", null, Deadline(HaClient.SEND_MS)) }
        assertEquals(1, outside.posts())
    }

    @Test
    fun withNoNetworkAnActionSaysSoAtOnceAndSendsNothing() {
        val ha = ha(route())
        val request = lockRequest(ha)
        home.seen.clear()
        net = NetNow(any = false, wifi = null, key = "none")
        assertEquals(Fired.Failed(NO_NETWORK), runBlocking { ha.fire(request) })
        assertTrue(home.seen.isEmpty() && outside.seen.isEmpty())
    }

    @Test
    fun aRequestThroughWifiWithoutInternetIsBoundToTheWifi() {
        // Stands for tying the request to the Wi-Fi network: marks what went through it.
        val wifi = Binding { builder -> builder.addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("X-Through", "wifi").build()) } }
        net = NetNow(any = true, wifi = WifiNow(internet = false, name = null, binding = wifi), key = "wifi")
        runBlocking { client(route()).states() }
        assertEquals("wifi", home.seen.single().getHeader("X-Through"))
        home.server.shutdown()
        runBlocking { client(route()).states() }
        assertNull(outside.seen.single().getHeader("X-Through"))
    }

    @Test
    fun thePageShowsTheLastKnownLocksWithNoNetwork() {
        val blobs = MapBlobs()
        var now = 1_000_000L
        val first = ha(cache = HaCache(blobs, "https://outside.example/"), now = { now })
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
    fun aFailedActionIsNotSentAgain() {
        val ha = ha(route())
        val request = lockRequest(ha)
        home.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                home.seen += request
                return if (request.method == "POST") MockResponse().setResponseCode(500) else MockResponse().setBody(LOCK)
            }
        }
        val result = runBlocking { ha.fire(request).also { ha.afterFire(request, it) } }
        assertTrue(result is Fired.Failed)
        assertEquals(1, home.posts())
        assertEquals(0, outside.posts())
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
        assertNull(wifiName("<unknown ssid>"))
        assertNull(wifiName(null))
        assertEquals("just now", HomeAssistantActions.agoWords(59_000))
        assertEquals("2 days ago", HomeAssistantActions.agoWords(49 * 3_600_000L))
    }

    companion object {
        private const val LOCK = """{"entity_id":"lock.front_door","state":"locked","attributes":{"friendly_name":"Front door","battery":80}}"""
    }
}
