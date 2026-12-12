package io.github.xerootg.gemstone.sources

import io.github.xerootg.gemstone.media.SourceAccess
import io.github.xerootg.gemstone.media.SourceTrouble
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerCallsTest {
    private var now = 1_000_000L
    private val calls = ServerCalls(true, SourceAccess(audio = true, video = false), { now })
    private var asked = 0

    private val down = ServerException(SourceTrouble.Unreachable, aboutServer = true, "no answer")

    private suspend fun ask(key: String, side: Boolean = false, fails: Boolean = false, market: Boolean = false): String? = try {
        calls.call(key, side, market) {
            asked++
            if (fails) throw down
            "answer to $key"
        }
    } catch (e: ServerException) {
        null
    }

    @Test
    fun aSideAnswerToTheCallThatFailedEndsTheTrouble() = runBlocking {
        ask("getArtists", fails = true)
        assertEquals(SourceTrouble.Unreachable, calls.access.value.trouble)
        val revision = calls.revision.value
        now += ServerCalls.FAIL_FAST_MS
        assertEquals("answer to getArtists", ask("getArtists", side = true))
        assertNull(calls.access.value.trouble)
        assertEquals(revision + 1, calls.revision.value)
    }

    @Test
    fun aSideAnswerToAnotherCallLeavesTheTroubleStanding() = runBlocking {
        ask("getArtists", fails = true)
        now += ServerCalls.FAIL_FAST_MS
        val revision = calls.revision.value
        assertEquals("answer to getSong", ask("getSong", side = true))
        assertEquals(SourceTrouble.Unreachable, calls.access.value.trouble)
        assertEquals(revision, calls.revision.value)
    }

    @Test
    fun aFailedSideCallFailsAtOnceForAWhileAndLeavesNoTrouble() = runBlocking {
        assertNull(ask("getArtistInfo2", side = true, fails = true))
        assertNull(calls.access.value.trouble)
        assertNull(ask("getArtistInfo2", side = true))
        assertEquals(1, asked)
        // Another call, or the lists, are not held up by it.
        assertEquals("answer to getSong", ask("getSong", side = true))
        now += ServerCalls.SIDE_FAIL_MS
        assertEquals("answer to getArtistInfo2", ask("getArtistInfo2", side = true))
        assertEquals(3, asked)
    }

    @Test
    fun aRetryLetsAFailedSideCallGoOutAgain() = runBlocking {
        ask("getArtistInfo2", side = true, fails = true)
        calls.retry()
        assertEquals("answer to getArtistInfo2", ask("getArtistInfo2", side = true))
        assertEquals(2, asked)
    }

    @Test
    fun sideAnswersDoNotPushOutTheListsAnswers() = runBlocking {
        val lists = (1..ServerCalls.RECENT).map { "list-$it" }
        for (key in lists) ask(key)
        for (n in 1..ServerCalls.SIDE_RECENT * 2) ask("side-$n", side = true)
        val before = asked
        for (key in lists) ask(key)
        assertEquals(before, asked)
    }

    @Test
    fun marketAnswersDoNotPushOutTheListsAnswers() = runBlocking {
        val lists = (1..ServerCalls.RECENT).map { "list-$it" }
        for (key in lists) ask(key)
        for (n in 1..ServerCalls.MARKET_RECENT * 2) ask("shelf-$n", market = true)
        val before = asked
        for (key in lists) ask(key)
        assertEquals(before, asked)
        // A market answer still serves the same call from the lists.
        ask("getAlbum?id=7", market = true)
        assertEquals("answer to getAlbum?id=7", ask("getAlbum?id=7"))
        assertEquals(before + 1, asked)
    }

    @Test
    fun aListServedFromASideAnswerAsksNothing() = runBlocking {
        ask("getArtists", side = true)
        assertEquals("answer to getArtists", ask("getArtists"))
        assertEquals(1, asked)
    }

    @Test
    fun anAnswerRunOutInOneStoreDoesNotHideAFreshOneInAnother() = runBlocking {
        ask("getAlbum?id=7")
        now += ServerCalls.RECENT_MS
        // The lists' answer has run out; the marketplace asks afresh and keeps its own.
        ask("getAlbum?id=7", market = true)
        assertEquals(2, asked)
        assertEquals("answer to getAlbum?id=7", ask("getAlbum?id=7", market = true))
        assertEquals(2, asked)
    }
}
