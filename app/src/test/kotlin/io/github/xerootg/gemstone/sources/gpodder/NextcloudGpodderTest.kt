package io.github.xerootg.gemstone.sources.gpodder

import io.github.xerootg.gemstone.media.SourceTrouble
import io.github.xerootg.gemstone.nextcloud.NextcloudAccount
import io.github.xerootg.gemstone.nextcloud.NextcloudCalls
import io.github.xerootg.gemstone.nextcloud.NextcloudLogin
import io.github.xerootg.gemstone.scrobbling.FakeBox
import io.github.xerootg.gemstone.scrobbling.MapValues
import io.github.xerootg.gemstone.sources.feeds.Feed
import io.github.xerootg.gemstone.sources.feeds.FeedEpisode
import io.github.xerootg.gemstone.sources.feeds.FeedStore
import io.github.xerootg.gemstone.sources.feeds.MemoryBlobs
import io.github.xerootg.gemstone.sources.feeds.PlayState
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.Credentials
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
import java.time.Instant
import java.util.concurrent.TimeUnit

/** Sync rounds against a Nextcloud with its gpodder sync app, as the requests and answers go over the wire. */
class NextcloudGpodderTest {
    private lateinit var server: MockWebServer
    private val calls = NextcloudCalls(OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build())
    private var now = Instant.parse("2026-01-01T00:00:00Z").toEpochMilli()
    private val store = FeedStore(MemoryBlobs(), MemoryBlobs()) { now }
    private val fresh = ArrayList<String>()
    private val prefs = MapValues()
    private val account = NextcloudAccount(prefs, FakeBox())

    private val showA = "https://a.example/feed"
    private val episode = FeedEpisode("https://a.example/1.mp3", "One", guid = "g1", durationMs = 200_000)
    private val apps = "/index.php/apps/gpoddersync"

    // By number: an upload is never retried, so it must not land first on an address family the
    // mock server does not listen on.
    private val base get() = server.url("/").newBuilder().host("127.0.0.1").build()

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
        account.save(NextcloudLogin(base, "sam@example.org", "app-pass-123"))
        store.subscribe(showA, Feed("A", episodes = listOf(episode)), null, null)
        store.beginSync("nextcloud/phone")
    }

    @After
    fun stop() = server.shutdown()

    private fun client() = NextcloudGpodderClient(calls, base, "sam@example.org", "phone", account::login)

    private fun sync() = GpodderSync(client(), store, "nextcloud/phone", "phone", { fresh += it }) { store.beginSync("nextcloud/phone"); true }

    private fun answer(body: String = "", code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body))

    @Test
    fun subscriptionsAndPlaysGoBothWaysThroughTheAppsOwnAddressesWithTheAppPassword() = runBlocking {
        store.setPlay(showA, episode, PlayState(60_000, 200_000, false, now), startedMs = 10_000, save = true)
        answer("""{"add":["https://b.example/feed"],"remove":[],"timestamp":10}""")
        answer("""{"timestamp":11}""")
        answer(
            """{"actions":[
                {"podcast":"https://b.example/feed","episode":"https://b.example/1.mp3","guid":"b1","action":"PLAY","timestamp":"2025-12-31T10:00:00","started":0,"position":90,"total":300},
                {"podcast":"https://b.example/feed","episode":"https://b.example/2.mp3","guid":"b2","action":"DOWNLOAD","timestamp":"2025-12-31T10:00:00","started":-1,"position":-1,"total":-1}
            ],"timestamp":20}""",
        )
        answer("""{"timestamp":21}""")
        sync().run()

        // No sign-in call and no device: the first request is already the subscriptions.
        val heard = server.takeRequest()
        assertEquals("GET", heard.method)
        assertEquals("$apps/subscriptions?since=0", heard.path)
        assertEquals(Credentials.basic("sam@example.org", "app-pass-123"), heard.getHeader("Authorization"))
        assertEquals(NextcloudCalls.USER_AGENT, heard.getHeader("User-Agent"))
        val up = server.takeRequest()
        assertEquals("POST", up.method)
        assertEquals("$apps/subscription_change/create", up.path)
        val sent = Json.parseToJsonElement(up.body.readUtf8()).jsonObject
        assertEquals(listOf(showA), sent["add"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertTrue(sent["remove"]!!.jsonArray.isEmpty())
        // Every kind of action is asked for, so "new" comes too.
        assertEquals("$apps/episode_action?since=0&allActions=true", server.takeRequest().path)
        val plays = server.takeRequest()
        assertEquals("$apps/episode_action/create", plays.path)
        val play = Json.parseToJsonElement(plays.body.readUtf8()).jsonArray.single().jsonObject
        assertEquals("play", play["action"]!!.jsonPrimitive.content)
        assertEquals(showA, play["podcast"]!!.jsonPrimitive.content)
        assertEquals(episode.url, play["episode"]!!.jsonPrimitive.content)
        assertEquals("g1", play["guid"]!!.jsonPrimitive.content)
        assertEquals(60L, play["position"]!!.jsonPrimitive.long)
        assertEquals("2026-01-01T00:00:00", play["timestamp"]!!.jsonPrimitive.content)

        // The new show is subscribed to and read; the app's capitals read as the play they are,
        // and a download, with no place, changes nothing.
        assertEquals(listOf("https://b.example/feed"), fresh)
        assertEquals(setOf(showA, "https://b.example/feed"), store.subscriptions().map { it.url }.toSet())
        assertEquals(90_000L, store.play("https://b.example/1.mp3")!!.positionMs)
        assertNull(store.play("https://b.example/2.mp3"))
        val after = store.sync()
        assertEquals(10L, after.subscriptionsSince)
        assertEquals(20L, after.actionsSince)
        assertTrue(after.added.isEmpty())
        assertTrue(after.plays.isEmpty())
    }

    @Test
    fun laterRoundsAskForActionsFromAWeekBeforeTheLastWordSoLateArrivalsAreHeard() = runBlocking {
        store.subscriptionsSent("nextcloud/phone", store.sync().added, emptySet(), emptyMap())
        store.actionsHeard("nextcloud/phone", 1_000_000)
        answer("""{"add":[],"remove":[],"timestamp":1000005}""")
        // Made before the last round, sent after it: still taken, being newer than what is known here.
        answer(
            """{"actions":[{"podcast":"$showA","episode":"${episode.url}","action":"play","timestamp":"2025-12-30T00:00:00","position":42,"total":200}],"timestamp":1000010}""",
        )
        sync().run()
        server.takeRequest()
        assertEquals("$apps/episode_action?since=${1_000_000 - NextcloudGpodderClient.LOOKBACK_S}&allActions=true", server.takeRequest().path)
        assertEquals(42_000L, store.play(episode.url)!!.positionMs)
        assertEquals(1_000_010L, store.sync().actionsSince)
    }

    @Test
    fun anUploadIsSentOnceAndWhatItCarriedWaitsForTheNextRound() {
        store.subscriptionsSent("nextcloud/phone", store.sync().added, emptySet(), emptyMap())
        store.setPlay(showA, episode, PlayState(60_000, 200_000, false, now), startedMs = 0, save = true)
        answer("""{"add":[],"remove":[],"timestamp":3}""")
        answer("""{"actions":[],"timestamp":4}""")
        // The connection drops once the upload has gone out; it may have arrived, so it is not sent again.
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        val failure = assertThrows(GpodderException::class.java) { runBlocking { sync().run() } }
        assertEquals(SourceTrouble.Unreachable, failure.trouble)
        assertEquals(3, server.requestCount)
        assertEquals(1, store.pendingPlays("nextcloud/phone").size)

        answer("""{"add":[],"remove":[],"timestamp":6}""")
        answer("""{"actions":[],"timestamp":7}""")
        answer("""{"timestamp":8}""")
        runBlocking { sync().run() }
        assertTrue(store.pendingPlays("nextcloud/phone").isEmpty())
    }

    @Test
    fun aRefusedAppPasswordOrAMissingAppSaysWhichAndKeepsEverythingWaiting() {
        answer(code = 401)
        assertEquals(SourceTrouble.WrongSignIn, assertThrows(GpodderException::class.java) { runBlocking { sync().run() } }.trouble)
        answer("<html>not found</html>", code = 404)
        val missing = assertThrows(GpodderException::class.java) { runBlocking { sync().run() } }
        assertEquals(SourceTrouble.Missing, missing.trouble)
        assertEquals(404, missing.status)
        assertEquals(setOf(showA), store.sync().added)
        assertEquals(0L, store.sync().subscriptionsSince)
    }

    @Test
    fun withoutTheAccountsSignInNothingIsAsked() {
        account.forget()
        assertEquals(SourceTrouble.SignedOut, assertThrows(GpodderException::class.java) { runBlocking { sync().run() } }.trouble)
        // Nor with a sign-in for another user on the same server.
        account.save(NextcloudLogin(base, "someone-else", "other-pass"))
        assertEquals(SourceTrouble.SignedOut, assertThrows(GpodderException::class.java) { runBlocking { sync().run() } }.trouble)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun choosingNextcloudAsksForTheAppFirst() = runBlocking {
        val podcasts = NextcloudPodcasts(prefs, account, calls)
        answer("<html>not found</html>", code = 404)
        assertEquals(NextcloudPodcasts.NO_APP, podcasts.choose())
        assertFalse(podcasts.chosen.value)
        assertNull(podcasts.syncingNow())

        answer("""{"add":[],"remove":[],"timestamp":9}""")
        assertNull(podcasts.choose())
        assertTrue(podcasts.chosen.value)
        assertEquals(NextcloudPodcasts.Who(base, "sam@example.org"), podcasts.syncingNow())
        // Kept: a launcher started again still syncs with Nextcloud.
        assertTrue(NextcloudPodcasts(prefs, account, calls).chosen.value)

        podcasts.drop()
        assertFalse(NextcloudPodcasts(prefs, account, calls).chosen.value)
    }

    @Test
    fun aServerOutOfReachIsChosenAnywayAndASignedOutAccountIsNot() = runBlocking {
        val podcasts = NextcloudPodcasts(prefs, account, calls)
        server.shutdown()
        assertNull(podcasts.choose())
        assertTrue(podcasts.chosen.value)
        podcasts.drop()
        account.forget()
        assertEquals(NextcloudPodcasts.SIGN_IN_FIRST, podcasts.choose())
        assertFalse(podcasts.chosen.value)
    }
}
