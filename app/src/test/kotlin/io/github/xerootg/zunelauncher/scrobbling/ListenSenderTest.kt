package io.github.xerootg.zunelauncher.scrobbling

import io.github.xerootg.zunelauncher.sources.feeds.MemoryBlobs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import io.github.xerootg.zunelauncher.sources.SecretBox
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class ListenSenderTest {
    private val server = MockWebServer().apply { start() }
    private val blobs = MemoryBlobs()
    private val queue = ListenQueue(blobs)
    private val settings = signedInSettings(server)

    @After
    fun stop() = server.shutdown()

    private fun ok() = MockResponse().setBody("""{"status":"ok"}""")

    private fun RecordedRequest.listenedAt(): List<Long> =
        Json.parseToJsonElement(body.readUtf8()).jsonObject["payload"]!!.jsonArray.map { it.jsonObject["listened_at"]!!.jsonPrimitive.long }

    @Test
    fun sendsOldestFirstInBatchesWithTheToken() = runBlocking {
        (1..120).forEach { queue.add(listen(it)) }
        repeat(3) { server.enqueue(ok()) }
        sender(settings, queue).flush()
        val first = server.takeRequest()
        assertEquals("/1/submit-listens", first.path)
        assertEquals("Token tok", first.getHeader("Authorization"))
        assertEquals((1..50).map { 1_700_000_000L + it }, first.listenedAt())
        assertEquals((51..100).map { 1_700_000_000L + it }, server.takeRequest().listenedAt())
        assertEquals((101..120).map { 1_700_000_000L + it }, server.takeRequest().listenedAt())
        assertEquals(0, queue.count.value)
    }

    @Test
    fun oneListenGoesAsSingle() = runBlocking {
        server.enqueue(ok())
        sender(settings, queue).keep(listen(1))
        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("single", body["listen_type"]!!.jsonPrimitive.content)
        assertEquals(0, queue.count.value)
    }

    @Test
    fun aSentListenIsNeverSentAgain() = runBlocking {
        server.enqueue(ok())
        val sending = sender(settings, queue)
        sending.keep(listen(1))
        sending.flush()
        sending.flush()
        assertEquals(1, server.requestCount)
    }

    @Test
    fun noAnswerAfterSendingDropsRatherThanRisksATwin() = runBlocking {
        (1..3).forEach { queue.add(listen(it)) }
        // The listens arrive whole but no answer ever comes back.
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        sender(settings, queue).flush()
        assertEquals(1, server.requestCount)
        assertEquals(0, queue.count.value)
    }

    @Test
    fun aServerThatNeverAnswersCostsOneBatchATryNotTheQueue() = runBlocking {
        (1..120).forEach { queue.add(listen(it)) }
        // Every request is read whole and never answered, as behind a proxy whose own wait is longer.
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
        }
        sender(settings, queue).flush()
        assertEquals(1, server.requestCount)
        assertEquals(70, queue.count.value)
        assertEquals((51..120).map(::listen), ListenQueue(blobs).oldest(100))
    }

    @Test
    fun aRedirectIsNotTakenForTheServerTakingTheListens() = runBlocking {
        (1..3).forEach { queue.add(listen(it)) }
        // A sign-in page in front of the server, which itself answers 200 to anything.
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = when (request.path) {
                "/1/submit-listens" -> MockResponse().setResponseCode(302).setHeader("Location", "/sign-in")
                else -> MockResponse().setBody("<html>sign in</html>")
            }
        }
        sender(settings, queue).flush()
        assertEquals(1, server.requestCount)
        assertEquals("/1/submit-listens", server.takeRequest().path)
        assertEquals(3, queue.count.value)
        assertEquals(null, settings.stuck.value)
    }

    @Test
    fun aTokenThePhoneCanNoLongerOpenSendsNothingAndSaysSo() = runBlocking {
        // The key store was reset: what is sealed no longer opens.
        val signIns = MapValues()
        ScrobbleSettings(MapValues(), signIns, FakeBox()).save(server.url("/").toString(), "owner", "tok")
        val lost = ScrobbleSettings(MapValues(), signIns, object : SecretBox by FakeBox() {
            override fun open(sealed: String): String? = null
        })
        queue.add(listen(1))
        sender(lost, queue).flush()
        assertEquals(0, server.requestCount)
        assertTrue(lost.unreadable.value)
        assertEquals(1, queue.count.value)
    }

    @Test
    fun whatNeverArrivedOrFailedStaysForLater() = runBlocking {
        (1..3).forEach { queue.add(listen(it)) }
        server.enqueue(MockResponse().setResponseCode(503))
        sender(settings, queue).flush()
        assertEquals(3, queue.count.value)
        // The server gone altogether: nothing can arrive.
        server.shutdown()
        sender(settings, queue).flush()
        assertEquals(3, queue.count.value)
        assertEquals((1..3).map(::listen), ListenQueue(blobs).oldest(10))
    }

    @Test
    fun aRefusedTokenStopsSendingAndKeepsTheQueue() = runBlocking {
        (1..3).forEach { queue.add(listen(it)) }
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":401,"error":"Invalid authorization token."}"""))
        val sending = sender(settings, queue)
        sending.flush()
        assertTrue(settings.refused.value)
        assertEquals(3, queue.count.value)
        sending.flush()
        sending.playingNow(listen(9))
        assertEquals(1, server.requestCount)
        // Saving a token again lets sending start again.
        settings.save(server.url("/").toString(), "owner", "tok2")
        assertFalse(settings.refused.value)
    }

    @Test
    fun aMalformedListenIsFoundAndDroppedAlone() = runBlocking {
        (1..4).forEach { queue.add(listen(it)) }
        val rejected = MockResponse().setResponseCode(400).setBody("""{"code":400,"error":"bad"}""")
        // 4 turned down, then the first 2 (with the bad one), then the bad one alone, which is
        // dropped; the other 3 then go together.
        repeat(3) { server.enqueue(rejected) }
        server.enqueue(ok())
        sender(settings, queue).flush()
        val sizes = List(server.requestCount) {
            Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["payload"]!!.jsonArray.size
        }
        assertEquals(listOf(4, 2, 1, 3), sizes)
        assertEquals(0, queue.count.value)
    }

    @Test
    fun playingNowIsSentOnceAndNeverQueued() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503))
        sender(settings, queue).playingNow(listen(1))
        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("playing_now", body["listen_type"]!!.jsonPrimitive.content)
        assertEquals(1, body["payload"]!!.jsonArray.size)
        assertEquals(null, body["payload"]!!.jsonArray[0].jsonObject["listened_at"])
        assertEquals(0, queue.count.value)
        assertTrue(blobs.texts.isEmpty())
    }

    @Test
    fun nothingGoesOutWhileScrobblingIsOff() = runBlocking {
        queue.add(listen(1))
        settings.chooseOn(false)
        sender(settings, queue).flush()
        sender(settings, queue).playingNow(listen(2))
        assertEquals(0, server.requestCount)
        assertEquals(1, queue.count.value)
    }

    @Test
    fun aBatchInFlightWhenSendingIsStoppedIsTakenOffAndNeverSentAgain() = runBlocking {
        (1..3).forEach { queue.add(listen(it)) }
        // The answer comes, but only after the service has begun to go away.
        server.enqueue(ok().setHeadersDelay(300, TimeUnit.MILLISECONDS))
        val sending = sender(settings, queue)
        val flushing = launch(Dispatchers.IO) { sending.flush() }
        server.takeRequest()
        flushing.cancelAndJoin()
        assertEquals(0, queue.count.value)
        assertEquals(0, ListenQueue(blobs).oldest(10).size)
        sending.flush()
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aServerThatDoesNotTakeListensMakesSendingWait() = runBlocking {
        (1..3).forEach { queue.add(listen(it)) }
        server.enqueue(MockResponse().setResponseCode(404))
        val sending = sender(settings, queue)
        sending.flush()
        assertEquals(Stuck.NotTaken, settings.stuck.value)
        assertEquals(3, queue.count.value)
        sending.flush()
        assertEquals(1, server.requestCount)
        // Saving the account again lets sending start again.
        settings.save(server.url("/").toString(), "owner", "tok")
        assertEquals(null, settings.stuck.value)
    }

    @Test
    fun aServerTurningEveryListenDownDropsOnlyAFew() = runBlocking {
        (1..10).forEach { queue.add(listen(it)) }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setResponseCode(400).setBody("""{"code":400,"error":"bad"}""")
        }
        sender(settings, queue).flush()
        assertEquals(Stuck.Malformed, settings.stuck.value)
        assertEquals(7, queue.count.value)
        assertEquals((4..10).map(::listen), queue.oldest(10))
    }

    @Test
    fun aBatchOutWhenTheProcessDiedIsNeverPostedAfterARestart() = runBlocking {
        (1..5).forEach { queue.add(listen(it)) }
        // A flush wrote the first two down as out and sent them; the process was killed before the answer.
        assertEquals(2, queue.out(2).size)
        val restarted = ListenQueue(blobs)
        server.enqueue(ok())
        sender(settings, restarted).flush()
        assertEquals(1, server.requestCount)
        assertEquals((3..5).map { 1_700_000_000L + it }, server.takeRequest().listenedAt())
        assertEquals(0, restarted.count.value)
    }

    @Test
    fun aGatewayGivingUpAfterTheListensWentOutDropsRatherThanRisksATwin() = runBlocking {
        (1..3).forEach { queue.add(listen(it)) }
        server.enqueue(MockResponse().setResponseCode(504))
        sender(settings, queue).flush()
        assertEquals(1, server.requestCount)
        assertEquals(0, queue.count.value)
    }

    @Test
    fun aListenHeardAsTheTokenIsForgottenIsNotKept() = runBlocking {
        settings.forget()
        queue.clear()
        sender(settings, queue).keep(listen(1))
        assertEquals(0, server.requestCount)
        assertEquals(0, queue.count.value)
        assertTrue(blobs.texts.isEmpty())
    }

    @Test
    fun aLateAnswerFromTheOldServerDoesNotHoldUpTheNewOne() = runBlocking {
        val newer = MockWebServer().apply { start() }
        try {
            queue.add(listen(1))
            // The old server answers only once the owner has saved another one.
            server.enqueue(MockResponse().setResponseCode(404).setHeadersDelay(300, TimeUnit.MILLISECONDS))
            val flushing = launch(Dispatchers.IO) { sender(settings, queue).flush() }
            server.takeRequest()
            settings.save(newer.url("/").toString(), "owner", "tok")
            flushing.join()
            assertEquals(null, settings.stuck.value)
        } finally {
            newer.shutdown()
        }
    }

    @Test
    fun readingTheQueueDuringASendTheServiceTurnsAwayLosesNothing() = runBlocking {
        (1..60).forEach { queue.add(listen(it)) }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                // The scrobbling page opens while the batch is on its way.
                queue.load()
                return MockResponse().setResponseCode(503)
            }
        }
        sender(settings, queue).flush()
        assertEquals(1, server.requestCount)
        assertEquals(60, queue.count.value)
        assertEquals((1..50).map(::listen), queue.out(50))
    }

    @Test
    fun aSecondSenderDuringASendSendsNothingAndLosesNothing() = runBlocking {
        (1..60).forEach { queue.add(listen(it)) }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                // Something else sends from the same queue while the first batch is out: it must
                // neither carry that batch again nor drop it.
                if (server.requestCount == 1) runBlocking { sender(settings, queue).flush() }
                return MockResponse().setResponseCode(429)
            }
        }
        sender(settings, queue).flush()
        assertEquals(1, server.requestCount)
        assertEquals(60, queue.count.value)
    }

    @Test
    fun aServerFailingBetweenRejectionsStillDropsOnlyAFew() = runBlocking {
        (1..10).forEach { queue.add(listen(it)) }
        // Every listen turned down as malformed, but the server fails after every two single ones,
        // which ends each flush before the count of rejections in a row is reached.
        var singles = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val size = Json.parseToJsonElement(request.body.readUtf8()).jsonObject["payload"]!!.jsonArray.size
                if (size == 1 && singles++ % 3 == 2) return MockResponse().setResponseCode(503)
                return MockResponse().setResponseCode(400).setBody("""{"code":400,"error":"bad"}""")
            }
        }
        val sending = sender(settings, queue)
        repeat(5) { sending.flush() }
        assertEquals(Stuck.Malformed, settings.stuck.value)
        assertEquals(7, queue.count.value)
    }

    @Test
    fun aLateRefusalFromTheOldAddressLeavesTheNewOneWithTheSameTokenAlone() = runBlocking {
        val newer = MockWebServer().apply { start() }
        try {
            queue.add(listen(1))
            server.enqueue(MockResponse().setResponseCode(401).setHeadersDelay(300, TimeUnit.MILLISECONDS))
            val flushing = launch(Dispatchers.IO) { sender(settings, queue).flush() }
            server.takeRequest()
            // The same token, saved for another address while the old one was answering.
            settings.save(newer.url("/").toString(), "owner", "tok")
            flushing.join()
            assertFalse(settings.refused.value)
        } finally {
            newer.shutdown()
        }
    }
}
