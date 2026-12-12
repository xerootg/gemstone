package io.github.xerootg.gemstone.sources.gpodder

import io.github.xerootg.gemstone.media.Album
import io.github.xerootg.gemstone.media.Artist
import io.github.xerootg.gemstone.media.Genre
import io.github.xerootg.gemstone.media.MediaId
import io.github.xerootg.gemstone.media.MediaSource
import io.github.xerootg.gemstone.media.Shelf
import io.github.xerootg.gemstone.media.SourceAccess
import io.github.xerootg.gemstone.media.Track
import io.github.xerootg.gemstone.nextcloud.NextcloudAccount
import io.github.xerootg.gemstone.nextcloud.NextcloudCalls
import io.github.xerootg.gemstone.nextcloud.NextcloudLogin
import io.github.xerootg.gemstone.scrobbling.FakeBox
import io.github.xerootg.gemstone.scrobbling.MapValues
import io.github.xerootg.gemstone.sources.Account
import io.github.xerootg.gemstone.sources.AccountStore
import io.github.xerootg.gemstone.sources.Sources
import io.github.xerootg.gemstone.sources.feeds.FeedCanned
import io.github.xerootg.gemstone.sources.feeds.FeedFetcher
import io.github.xerootg.gemstone.sources.feeds.FeedSource
import io.github.xerootg.gemstone.sources.feeds.FeedStore
import io.github.xerootg.gemstone.sources.feeds.MemoryBlobs
import io.github.xerootg.gemstone.sources.jellyfin.JellyfinClientInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/** Which sync account keeps the podcasts in step when both a gpodder account and Nextcloud are there. */
class PodcastSyncChoiceTest {
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
    private lateinit var gpodder: MockWebServer
    private lateinit var nextcloud: MockWebServer
    private val prefs = MapValues()
    private val signIns = MapValues()

    // Each answers every call as an empty round would, so any call that went out is counted.
    private fun syncServer() = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = MockResponse().setBody(
                when {
                    request.method == "POST" -> """{"timestamp":1}"""
                    "episode" in request.path.orEmpty() -> """{"actions":[],"timestamp":1}"""
                    else -> """{"add":[],"remove":[],"timestamp":1}"""
                },
            )
        }
        start()
    }

    @Before
    fun start() {
        gpodder = syncServer()
        nextcloud = syncServer()
    }

    private var made: Sources? = null

    // Every sync account is let go while the servers still answer, so no round outlives the test.
    @After
    fun stop() = runBlocking {
        made?.let { sources ->
            sources.remove("gpodder-1")
            sources.stopSyncingPodcastsWithNextcloud()
            withTimeout(5_000) { while (sources.servers.value.isNotEmpty()) delay(20) }
            delay(200)
        }
        gpodder.shutdown()
        nextcloud.shutdown()
    }

    private fun sources(): Sources {
        val feeds = FeedSource(FeedStore(MemoryBlobs(), MemoryBlobs()) { 0 }, FeedFetcher(http, FeedCanned.parser()), {})
        val store = AccountStore(signIns, FakeBox())
        store.save(
            Account("gpodder-1", Account.GPODDER, gpodder.url("/").toString(), "ann", "gpodder", "phone"),
            GpodderClient.json.encodeToString(GpodderAuth.serializer(), GpodderAuth("pw", "phone")),
        )
        val account = NextcloudAccount(prefs, FakeBox()).apply { save(NextcloudLogin(nextcloud.url("/"), "sam", "app-pass")) }
        val podcasts = NextcloudPodcasts(prefs, account, NextcloudCalls(http))
        return Sources(NoMedia, feeds, store, http, JellyfinClientInfo("1", "Test Phone"), nextcloudPodcasts = podcasts).also { made = it }
    }

    @Test
    fun chosenNextcloudSyncsAndTheGpodderAccountWaitsUntilItIsNoLongerChosen() = runBlocking {
        prefs.put(NextcloudPodcasts.KEY, "nextcloud")
        val sources = sources()
        withTimeout(5_000) { while (nextcloud.requestCount < 2) delay(20) }
        assertTrue(NextcloudPodcasts.ID in sources.servers.value)
        assertTrue("gpodder-1" in sources.servers.value)
        delay(GpodderSource.SETTLE_MS + 500)
        // Kept, but asked nothing: two accounts never pull the subscriptions two ways.
        assertEquals(0, gpodder.requestCount)
        assertTrue(nextcloud.takeRequest().path!!.startsWith("/index.php/apps/gpoddersync/"))

        sources.stopSyncingPodcastsWithNextcloud()
        withTimeout(5_000) { while (gpodder.requestCount < 2) delay(20) }
        assertTrue(NextcloudPodcasts.ID !in sources.servers.value)
        assertEquals(null, prefs.get(NextcloudPodcasts.KEY))
    }

    @Test
    fun anAnswerForAnAccountReplacedWhileItWasAskedChoosesNothing() = runBlocking {
        val account = NextcloudAccount(prefs, FakeBox()).apply { save(NextcloudLogin(nextcloud.url("/"), "sam", "app-pass")) }
        // The owner signs in as someone else while the first account's answer is on its way.
        nextcloud.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                account.save(NextcloudLogin(nextcloud.url("/"), "kim", "other-pass"))
                return MockResponse().setBody("""{"add":[],"remove":[],"timestamp":1}""")
            }
        }
        val podcasts = NextcloudPodcasts(prefs, account, NextcloudCalls(http))
        assertEquals(NextcloudPodcasts.CHANGED, podcasts.choose())
        assertFalse(podcasts.chosen.value)
        assertEquals(null, prefs.get(NextcloudPodcasts.KEY))
    }

    @Test
    fun notChosenTheGpodderAccountSyncsAndNextcloudIsNeverAsked() = runBlocking {
        val sources = sources()
        withTimeout(5_000) { while (gpodder.requestCount < 2) delay(20) }
        assertTrue(NextcloudPodcasts.ID !in sources.servers.value)
        assertEquals(0, nextcloud.requestCount)
    }
}

// The phone's own music, of which there is none.
private object NoMedia : MediaSource {
    override val name = "phone"
    override val shelves = emptySet<Shelf>()
    override val access = MutableStateFlow(SourceAccess(audio = true, video = false))
    override val revision = MutableStateFlow(0)
    override suspend fun artists() = emptyList<Artist>()
    override suspend fun albums(within: MediaId, limit: Int) = emptyList<Album>()
    override suspend fun albumPage(from: Int, count: Int) = emptyList<Album>()
    override suspend fun tracks(within: MediaId) = emptyList<Track>()
    override suspend fun trackPage(from: Int, count: Int) = emptyList<Track>()
    override suspend fun genres() = emptyList<Genre>()
}
