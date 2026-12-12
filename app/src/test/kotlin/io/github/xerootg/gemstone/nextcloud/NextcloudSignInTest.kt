package io.github.xerootg.gemstone.nextcloud

import io.github.xerootg.gemstone.backup.InstallBox
import io.github.xerootg.gemstone.backup.MapFile
import io.github.xerootg.gemstone.nextcloud.NextcloudLoginFlow.Poll
import io.github.xerootg.gemstone.nextcloud.NextcloudLoginFlow.Started
import io.github.xerootg.gemstone.sources.KeyValues
import io.github.xerootg.gemstone.sources.SecretBox
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sign-in's state machine, one event at a time: every call to the server is answered when the
 * test says, on one thread with virtual time, so each order of events is played out exactly.
 */
class NextcloudSignInTest {
    private val values = MapFile()
    private val box = InstallBox()
    private val home = "https://cloud.example/".toHttpUrl()
    private val grant = NextcloudLogin(home, "sam@example.org", "app-pass-123")

    /** A server whose every answer is chosen by the test; each call is recorded. */
    private class FakeServer : NextcloudServer {
        val starts = mutableListOf<HttpUrl>()
        val polls = mutableListOf<Started>()
        val deletes = mutableListOf<NextcloudLogin>()
        val reads = mutableListOf<NextcloudLogin>()
        var onStart: suspend (HttpUrl) -> Started = { Started(it, it.resolve("login/v2/flow/abc").toString(), "poll-token-${it.host}") }
        var onPoll: suspend (Started) -> Poll = { Poll.Pending }
        var onDescribe: suspend (NextcloudLogin) -> Pair<NextcloudUser, NextcloudCapabilities> = { NextcloudUser("sam", "Sam Example") to NextcloudCapabilities("31.0.4") }
        var onDelete: suspend (NextcloudLogin) -> Unit = {}

        override suspend fun start(server: HttpUrl): Started = onStart(server.also { starts += it })

        override suspend fun poll(started: Started): Poll = onPoll(started.also { polls += it })

        override suspend fun describe(login: NextcloudLogin) = onDescribe(login.also { reads += it })

        override suspend fun deleteAppPassword(login: NextcloudLogin) = onDelete(login.also { deletes += it })
    }

    private val fake = FakeServer()

    // Where the launcher's work runs: on the test's one thread, and counted as work still to do,
    // so advancing until idle plays every answer and every pause out.
    private lateinit var root: CoroutineScope

    private fun play(body: suspend TestScope.() -> Unit): TestResult = runTest {
        root = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            body()
        } finally {
            root.cancel()
        }
    }

    private fun TestScope.rig(
        scope: CoroutineScope = root,
        keys: SecretBox = box,
        file: MapFile = values,
        // When given, keeping a grant for the account waits for it.
        gate: CompletableDeferred<Unit>? = null,
    ): Nextcloud {
        val account = NextcloudAccount(file, keys)
        return Nextcloud(
            account, NextcloudWaiting(file, keys), NextcloudCleanup(file, keys),
            NextcloudClient(NextcloudCalls(OkHttpClient())), scope,
            { testScheduler.currentTime }, { WALL + testScheduler.currentTime }, fake,
            keep = { gate?.await(); account.seal(it) },
        )
    }

    private fun waits() = NextcloudWaiting(values, box).read()

    // A process of its own, to be closed by the phone with nothing else running.
    private fun process() = CoroutineScope(root.coroutineContext + Job(root.coroutineContext[Job]))

    private fun TestScope.start(nextcloud: Nextcloud, typed: String = "cloud.example"): Nextcloud.Start {
        val answer = async { nextcloud.startSignIn(typed) }
        runCurrent()
        return answer.getCompleted()
    }

    private fun offline(): Nothing = throw NextcloudException(NextcloudException.Kind.Offline)

    @Test
    fun startingOpensTheServersPageAndShowsTheServerBeingAsked(): TestResult = play {
        val nextcloud = rig()
        assertEquals(Nextcloud.Start.Open("https://cloud.example/login/v2/flow/abc"), start(nextcloud))
        assertEquals(Nextcloud.Phase.Waiting("https://cloud.example/", "https://cloud.example/login/v2/flow/abc"), nextcloud.state.value.phase)
        assertFalse((nextcloud.state.value.phase as Nextcloud.Phase.Waiting).plainHttp)
        // Kept on disk with the token sealed.
        assertFalse("poll-token" in values.map[NextcloudWaiting.KEY] as String)
        nextcloud.stopSignIn()
    }

    @Test
    fun aGrantIsKeptSealedAndTheServerIsRead(): TestResult = play {
        var asked = 0
        fake.onPoll = { if (++asked < 3) Poll.Pending else Poll.Granted(grant) }
        val nextcloud = rig()
        start(nextcloud)
        advanceUntilIdle()
        assertEquals(3, fake.polls.size)
        assertEquals(Nextcloud.Phase.SignedIn("https://cloud.example/", "sam@example.org", "Sam Example", "31.0.4"), nextcloud.state.value.phase)
        assertEquals(grant, nextcloud.account.login())
        assertEquals("sam", nextcloud.account.userId())
        assertNull(values.map[NextcloudWaiting.KEY])
        assertTrue(fake.deletes.isEmpty())
    }

    @Test
    fun aSignInNeverGrantedRunsOutAfterTwentyMinutesAndKeepsTheAddress(): TestResult = play {
        fake.onPoll = { if (fake.polls.size % 2 == 0) offline() else Poll.Pending }
        val nextcloud = rig()
        start(nextcloud)
        advanceUntilIdle()
        assertEquals((NextcloudLoginFlow.LIFETIME_MS / NextcloudLoginFlow.EVERY_MS).toInt(), fake.polls.size)
        assertEquals(Nextcloud.Snapshot(Nextcloud.Phase.SignedOut("https://cloud.example/"), ended = Nextcloud.RAN_OUT), nextcloud.state.value)
        assertNull(values.map[NextcloudWaiting.KEY])
        nextcloud.dismissEnded()
        runCurrent()
        assertNull(nextcloud.state.value.ended)
    }

    @Test
    fun stoppingAWaitLetsTheAskOnItsWayFinishAndDeletesWhatItGranted(): TestResult = play {
        val answer = CompletableDeferred<Poll>()
        fake.onPoll = { answer.await() }
        val nextcloud = rig()
        start(nextcloud)
        assertEquals(1, fake.polls.size)
        // Stopped while the server is handing over the app password.
        nextcloud.stopSignIn()
        runCurrent()
        assertEquals(Nextcloud.Phase.SignedOut("https://cloud.example/"), nextcloud.state.value.phase)
        // Kept on disk as stopped, still to be asked.
        assertTrue(waits().single().draining)
        answer.complete(Poll.Granted(grant))
        advanceUntilIdle()
        assertEquals(listOf(grant), fake.deletes)
        assertNull(nextcloud.account.login())
        assertEquals(Nextcloud.Phase.SignedOut("https://cloud.example/"), nextcloud.state.value.phase)
        assertTrue(nextcloud.state.value.cleanups.isEmpty())
        assertNull(values.map[NextcloudCleanup.KEY])
        // Nothing asked once its grant was collected, and nothing left on disk.
        assertEquals(1, fake.polls.size)
        assertNull(values.map[NextcloudWaiting.KEY])
    }

    @Test
    fun aGrantMadeAfterTheWaitWasStoppedIsCollectedAndDeleted(): TestResult = play {
        var granted = false
        fake.onPoll = { if (granted) Poll.Granted(grant) else Poll.Pending }
        val nextcloud = rig()
        start(nextcloud)
        testScheduler.advanceTimeBy(30_000L)
        nextcloud.stopSignIn()
        runCurrent()
        val asked = fake.polls.size
        // The owner grants access in the browser between two asks, after the stop.
        granted = true
        advanceUntilIdle()
        assertEquals(asked + 1, fake.polls.size)
        assertEquals(listOf(grant), fake.deletes)
        assertNull(nextcloud.account.login())
        // Silent: the page shows the sign-in as stopped, with nothing to say.
        assertEquals(Nextcloud.Snapshot(Nextcloud.Phase.SignedOut("https://cloud.example/")), nextcloud.state.value)
        assertNull(values.map[NextcloudWaiting.KEY])
        assertNull(values.map[NextcloudCleanup.KEY])
    }

    @Test
    fun aStoppedWaitsGrantLeavesItsWaitOnlyOnceTheAppPasswordIsSealedOnTheList(): TestResult = play {
        val order = mutableListOf<String>()
        val file = object : KeyValues {
            override fun get(key: String) = values.get(key)

            override fun put(key: String, value: String?) {
                if (key == NextcloudCleanup.KEY && value?.contains("appPassword") == true) order += "sealed"
                if (key == NextcloudWaiting.KEY && value == null) order += "cleared"
                values.put(key, value)
            }
        }
        var granted = false
        fake.onPoll = { if (granted) Poll.Granted(grant) else Poll.Pending }
        val nextcloud = Nextcloud(
            NextcloudAccount(file, box), NextcloudWaiting(file, box), NextcloudCleanup(file, box),
            NextcloudClient(NextcloudCalls(OkHttpClient())), root,
            { testScheduler.currentTime }, { WALL + testScheduler.currentTime }, fake,
        )
        start(nextcloud)
        nextcloud.stopSignIn()
        runCurrent()
        granted = true
        advanceUntilIdle()
        assertEquals(listOf(grant), fake.deletes)
        assertEquals(listOf("sealed", "cleared"), order)
        assertNull(values.map[NextcloudWaiting.KEY])
    }

    @Test
    fun aStoppedWaitWithAnUnansweredAskLeavesALineToRemoveItByHand(): TestResult = play {
        var calls = 0
        val nextcloud = rig()
        start(nextcloud)
        nextcloud.stopSignIn()
        runCurrent()
        // One ask after the stop is lost on the way; the server may have handed the app password over then.
        fake.onPoll = { if (++calls == 1) offline() else Poll.Pending }
        testScheduler.advanceTimeBy(NextcloudLoginFlow.EVERY_MS + 1)
        assertTrue((waits().single() as NextcloudWaiting.Found.Resumable).unsure)
        advanceUntilIdle()
        assertNull(values.map[NextcloudWaiting.KEY])
        assertEquals(1, nextcloud.state.value.cleanups.size)
        val line = nextcloud.state.value.cleanups.single()
        assertEquals("https://cloud.example/", line.server)
        assertFalse(line.canRetry)
        assertTrue(fake.deletes.isEmpty())
    }

    @Test
    fun anUnansweredAskIsRememberedAcrossARestart(): TestResult = play {
        val first = process()
        val closing = rig(first)
        start(closing)
        closing.stopSignIn()
        runCurrent()
        fake.onPoll = { offline() }
        testScheduler.advanceTimeBy(NextcloudLoginFlow.EVERY_MS + 1)
        first.cancel()

        fake.onPoll = { Poll.Pending }
        val reopened = rig()
        advanceUntilIdle()
        assertNull(values.map[NextcloudWaiting.KEY])
        assertFalse(reopened.state.value.cleanups.single().canRetry)
    }

    @Test
    fun aStoppedWaitPickedUpAfterARestartLeavesALineWhenItsTimeIsUp(): TestResult = play {
        val first = process()
        val closing = rig(first)
        start(closing)
        closing.stopSignIn()
        runCurrent()
        // Closed with an ask on its way: its answer is never seen.
        first.cancel()

        val reopened = rig()
        runCurrent()
        assertTrue((waits().single() as NextcloudWaiting.Found.Resumable).unsure)
        advanceUntilIdle()
        assertNull(values.map[NextcloudWaiting.KEY])
        assertFalse(reopened.state.value.cleanups.single().canRetry)
        assertTrue(fake.deletes.isEmpty())
    }

    @Test
    fun aWaitFoundBesideItsGrantOnTheCleanupListLeavesNoOtherLine(): TestResult = play {
        // Closed after the grant was sealed on the list but before its wait was let go.
        val kept = NextcloudWaiting(values, box)
        kept.save(Started(home, "page", "poll-token"), WALL + 60_000L, id = "a")
        kept.drain("a")
        kept.collected("a")
        val list = NextcloudCleanup(values, box)
        list.write(listOf(NextcloudCleanup.Entry("1", "https://cloud.example/", "sam@example.org", list.seal("app-pass-123"), wait = "a")))
        val nextcloud = rig()
        advanceUntilIdle()
        assertNull(values.map[NextcloudWaiting.KEY])
        assertNull(nextcloud.state.value.ended)
        assertEquals(listOf(grant), fake.deletes)
        assertTrue(nextcloud.state.value.cleanups.isEmpty())
        assertNull(values.map[NextcloudCleanup.KEY])
    }

    @Test
    fun aWaitFoundBesideTheAccountItGrantedSaysNothingWasLost(): TestResult = play {
        // Closed after the account was kept but before its wait was let go.
        val kept = NextcloudWaiting(values, box)
        kept.save(Started(home, "page", "poll-token"), WALL + 60_000L, id = "a")
        kept.collected("a")
        val account = NextcloudAccount(values, box)
        account.save(account.seal(grant), "a")
        val nextcloud = rig()
        advanceUntilIdle()
        assertNull(values.map[NextcloudWaiting.KEY])
        assertNull(nextcloud.state.value.ended)
        assertTrue(nextcloud.state.value.phase is Nextcloud.Phase.SignedIn)
        assertTrue(fake.deletes.isEmpty())
    }

    @Test
    fun aWaitFoundBesideItsOwnRemovalLineAddsNoSecond(): TestResult = play {
        // Closed after the line was written but before its wait was let go.
        val kept = NextcloudWaiting(values, box)
        kept.save(Started(home, "page", "poll-token"), WALL - 1, id = "a")
        kept.drain("a")
        NextcloudCleanup(values, box).write(listOf(NextcloudCleanup.Entry("1", "https://cloud.example/", "", failed = true, wait = "a")))
        val nextcloud = rig()
        advanceUntilIdle()
        assertNull(values.map[NextcloudWaiting.KEY])
        assertEquals(1, nextcloud.state.value.cleanups.size)
    }

    @Test
    fun aCurrentWaitPickedUpAfterARestartAndThenStoppedLeavesALine(): TestResult = play {
        NextcloudWaiting(values, box).save(Started(home, "page", "poll-token"), WALL + 60_000L)
        val nextcloud = rig()
        runCurrent()
        assertTrue(nextcloud.state.value.phase is Nextcloud.Phase.Waiting)
        nextcloud.stopSignIn()
        advanceUntilIdle()
        assertNull(values.map[NextcloudWaiting.KEY])
        assertFalse(nextcloud.state.value.cleanups.single().canRetry)
    }

    @Test
    fun aStoppedWaitIsAskedSilentlyUntilItsTimeIsUp(): TestResult = play {
        val nextcloud = rig()
        start(nextcloud)
        testScheduler.advanceTimeBy(5 * 60_000L)
        nextcloud.stopSignIn()
        advanceUntilIdle()
        // Asked over the whole twenty minutes from the start, and no longer.
        assertEquals((NextcloudLoginFlow.LIFETIME_MS / NextcloudLoginFlow.EVERY_MS).toInt(), fake.polls.size)
        assertEquals(NextcloudLoginFlow.LIFETIME_MS, testScheduler.currentTime)
        assertEquals(Nextcloud.Snapshot(Nextcloud.Phase.SignedOut("https://cloud.example/")), nextcloud.state.value)
        assertNull(values.map[NextcloudWaiting.KEY])
        assertTrue(fake.deletes.isEmpty())
    }

    @Test
    fun aStoppedWaitIsStillAskedAfterTheLauncherWasClosed(): TestResult = play {
        val first = process()
        val closing = rig(first)
        start(closing)
        closing.stopSignIn()
        runCurrent()
        first.cancel()

        testScheduler.advanceTimeBy(60_000L)
        val gate = CompletableDeferred<Poll>()
        fake.onPoll = { gate.await() }
        val asked = fake.polls.size
        val reopened = rig()
        runCurrent()
        // Asked again, but not shown as a sign-in under way.
        assertEquals(asked + 1, fake.polls.size)
        assertEquals(Nextcloud.Snapshot(Nextcloud.Phase.SignedOut()), reopened.state.value)
        gate.complete(Poll.Granted(grant))
        advanceUntilIdle()
        assertEquals(listOf(grant), fake.deletes)
        assertNull(reopened.account.login())
        assertNull(values.map[NextcloudWaiting.KEY])
    }

    @Test
    fun aGrantKeptAfterAReplacementStartedLeavesTheReplacementsWait(): TestResult = play {
        val gate = CompletableDeferred<Unit>()
        fake.onPoll = { if (it.server == home) Poll.Granted(grant) else Poll.Pending }
        val nextcloud = rig(gate = gate)
        start(nextcloud)
        assertEquals(Nextcloud.Phase.Finishing("https://cloud.example/"), nextcloud.state.value.phase)
        // Replaced while the app password is being sealed; the new wait is kept on disk.
        assertTrue(start(nextcloud, "other.example") is Nextcloud.Start.Open)
        assertEquals(2, waits().size)
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf(grant), fake.deletes)
        assertNull(nextcloud.account.login())
        val left = waits().single() as NextcloudWaiting.Found.Resumable
        assertEquals("https://other.example/", left.started.server.toString())
        assertFalse(left.draining)
        assertEquals("https://other.example/", (nextcloud.state.value.phase as Nextcloud.Phase.Waiting).server)
    }

    @Test
    fun aGrantKeptBeforeAReplacementWasStartedLeavesTheReplacementsWaitToo(): TestResult = play {
        val gate = CompletableDeferred<Unit>()
        val other = CompletableDeferred<Started>()
        fake.onPoll = { if (it.server == home) Poll.Granted(grant) else Poll.Pending }
        fake.onStart = { if (it == home) Started(it, "https://cloud.example/page", "poll-token-home") else other.await() }
        val nextcloud = rig(gate = gate)
        start(nextcloud)
        val replacing = async { nextcloud.startSignIn("other.example") }
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf(grant), fake.deletes)
        assertTrue(waits().isEmpty())
        other.complete(Started("https://other.example/".toHttpUrl(), "https://other.example/page", "poll-token-other"))
        runCurrent()
        assertTrue(replacing.getCompleted() is Nextcloud.Start.Open)
        assertEquals("https://other.example/", (waits().single() as NextcloudWaiting.Found.Resumable).started.server.toString())
    }

    @Test
    fun theLauncherClosedWhileAStoppedGrantWasSealedLeavesALineToRemoveItByHand(): TestResult = play {
        val first = process()
        fake.onPoll = { Poll.Granted(grant) }
        val closing = rig(first, gate = CompletableDeferred())
        start(closing)
        closing.stopSignIn()
        runCurrent()
        // The wait is still on disk, as its app password was not kept anywhere, and marked stopped.
        assertTrue(waits().single().draining)
        first.cancel()

        val asked = fake.polls.size
        val reopened = rig()
        runCurrent()
        // Stopped, so no lost line, but one naming the server where the app password may be.
        assertNull(reopened.state.value.ended)
        val line = reopened.state.value.cleanups.single()
        assertEquals("https://cloud.example/", line.server)
        assertFalse(line.canRetry)
        // Its token was used up, so it is not asked again.
        assertEquals(asked, fake.polls.size)
        assertNull(values.map[NextcloudWaiting.KEY])
    }

    @Test
    fun replacingAWaitDeletesWhatTheOldOneGrantedAndKeepsTheNewOneWaiting(): TestResult = play {
        val old = CompletableDeferred<Poll>()
        fake.onPoll = { if (it.server == home) old.await() else Poll.Pending }
        val nextcloud = rig()
        start(nextcloud)
        start(nextcloud, "other.example")
        old.complete(Poll.Granted(grant))
        runCurrent()
        assertEquals(listOf(grant), fake.deletes)
        assertEquals("https://other.example/", (nextcloud.state.value.phase as Nextcloud.Phase.Waiting).server)
        assertNull(nextcloud.account.login())
        nextcloud.stopSignIn()
    }

    @Test
    fun aGrantForAWaitStoppedWhileItWasBeingKeptIsDeletedAndAFailedDeletionStaysOnThePage(): TestResult = play {
        lateinit var nextcloud: Nextcloud
        // The owner stops the sign-in while the key store is sealing the app password.
        val slow = object : SecretBox {
            override fun seal(plain: String): String {
                if (plain == grant.appPassword) nextcloud.stopSignIn()
                return box.seal(plain)
            }

            override fun open(sealed: String) = box.open(sealed)
        }
        fake.onPoll = { Poll.Granted(grant) }
        fake.onDelete = { offline() }
        nextcloud = rig(keys = slow)
        start(nextcloud)
        advanceUntilIdle()
        assertNull(nextcloud.account.login())
        assertEquals(listOf(grant), fake.deletes)
        val owed = nextcloud.state.value.cleanups.single()
        assertEquals(Nextcloud.Cleanup(owed.id, "https://cloud.example/", canRetry = true), owed)
        assertFalse("app-pass-123" in values.map[NextcloudCleanup.KEY] as String)

        // Asked again when the page opens; once the server hears it, it goes.
        fake.onDelete = {}
        nextcloud.refresh()
        advanceUntilIdle()
        assertTrue(nextcloud.state.value.cleanups.isEmpty())
        assertEquals(2, fake.deletes.size)
    }

    @Test
    fun aSignOutTheServerDoesNotHearStaysOnThePageThroughNewSignInsAndARestart(): TestResult = play {
        NextcloudAccount(values, box).save(NextcloudLogin(home, "sam", "old-pass"))
        fake.onDelete = { offline() }
        val first = process()
        val nextcloud = rig(first)
        nextcloud.signOut()
        advanceUntilIdle()
        assertNull(nextcloud.account.login())
        assertEquals(Nextcloud.Phase.SignedOut("https://cloud.example/"), nextcloud.state.value.phase)
        val owed = nextcloud.state.value.cleanups.single()
        assertTrue(owed.canRetry)

        // A new sign-in started, stopped, and run out leaves it shown throughout.
        start(nextcloud)
        assertEquals(listOf(owed), nextcloud.state.value.cleanups)
        nextcloud.stopSignIn()
        runCurrent()
        assertEquals(listOf(owed), nextcloud.state.value.cleanups)
        start(nextcloud)
        advanceUntilIdle()
        assertEquals(Nextcloud.RAN_OUT, nextcloud.state.value.ended)
        assertEquals(listOf(owed), nextcloud.state.value.cleanups)

        // The phone closes the launcher; the next one still owes it, and asks again as it starts.
        first.cancel()
        val tries = fake.deletes.size
        val again = rig()
        advanceUntilIdle()
        assertEquals(listOf(owed), again.state.value.cleanups)
        assertEquals(tries + 1, fake.deletes.size)
        assertEquals(NextcloudLogin(home, "sam", "old-pass"), fake.deletes.last())

        // Let go of by the owner, it is asked no more.
        again.dismissCleanup(owed.id)
        runCurrent()
        assertTrue(again.state.value.cleanups.isEmpty())
        assertNull(values.map[NextcloudCleanup.KEY])
    }

    @Test
    fun aSignOutCutOffBeforeTheAccountWasForgottenIsFinishedAtTheNextStart(): TestResult = play {
        val account = NextcloudAccount(values, box)
        account.save(NextcloudLogin(home, "sam", "old-pass"))
        val kept = account.sealed()!!
        NextcloudCleanup(values, box).write(listOf(NextcloudCleanup.Entry("1", kept.server, kept.loginName, kept.appPassword)))
        val nextcloud = rig()
        advanceUntilIdle()
        assertEquals(Nextcloud.Phase.SignedOut("https://cloud.example/"), nextcloud.state.value.phase)
        assertEquals(listOf(NextcloudLogin(home, "sam", "old-pass")), fake.deletes)
        assertNull(values.map[NextcloudCleanup.KEY])
    }

    @Test
    fun aWaitPickedUpAfterTheLauncherWasClosedShowsItsServerAndSignsIn(): TestResult = play {
        val first = process()
        val closing = rig(first)
        start(closing, "http://cloud.example")
        first.cancel()

        // A new launcher on the same files, ten minutes on; the owner has granted access meanwhile.
        testScheduler.advanceTimeBy(10 * 60_000L)
        val gate = CompletableDeferred<Poll>()
        fake.onPoll = { gate.await() }
        val reopened = rig()
        runCurrent()
        val waiting = reopened.state.value.phase as Nextcloud.Phase.Waiting
        assertEquals("http://cloud.example/", waiting.server)
        assertTrue(waiting.plainHttp)
        gate.complete(Poll.Granted(NextcloudLogin("http://cloud.example/".toHttpUrl(), "sam", "app-pass-123")))
        advanceUntilIdle()
        assertTrue(reopened.state.value.phase is Nextcloud.Phase.SignedIn)
        assertEquals("app-pass-123", reopened.account.login()?.appPassword)
        assertNull(values.map[NextcloudWaiting.KEY])
    }

    @Test
    fun stoppingAWaitPickedUpLeavesItsAddressToSignInAgain(): TestResult = play {
        val first = process()
        start(rig(first))
        first.cancel()
        val reopened = rig()
        runCurrent()
        assertTrue(reopened.state.value.phase is Nextcloud.Phase.Waiting)
        reopened.stopSignIn()
        runCurrent()
        assertEquals(Nextcloud.Phase.SignedOut("https://cloud.example/"), reopened.state.value.phase)
        assertTrue(waits().single().draining)
        advanceUntilIdle()
        assertNull(values.map[NextcloudWaiting.KEY])
    }

    @Test
    fun aSecondCurrentWaitFoundAtStartIsMarkedStoppedOnDiskToo(): TestResult = play {
        val kept = NextcloudWaiting(values, box)
        kept.save(Started(home, "https://cloud.example/page-a", "token-a"), WALL + 60_000L, id = "a")
        kept.save(Started("https://other.example/".toHttpUrl(), "https://other.example/page-b", "token-b"), WALL + 60_000L, id = "b")
        val nextcloud = rig()
        runCurrent()
        assertEquals(Nextcloud.Phase.Waiting("https://cloud.example/", "https://cloud.example/page-a"), nextcloud.state.value.phase)
        assertEquals(mapOf("a" to false, "b" to true), waits().associate { it.id to it.draining })
        nextcloud.stopSignIn()
        advanceUntilIdle()
        assertNull(values.map[NextcloudWaiting.KEY])
    }

    @Test
    fun aStoppedWaitLostWhileClosedLeavesALineToRemoveItByHand(): TestResult = play {
        val kept = NextcloudWaiting(values, box)
        kept.save(Started(home, "page", "poll-token"), WALL - 1, id = "a")
        kept.drain("a")
        val nextcloud = rig()
        advanceUntilIdle()
        assertNull(values.map[NextcloudWaiting.KEY])
        assertNull(nextcloud.state.value.ended)
        val line = nextcloud.state.value.cleanups.single()
        assertEquals("https://cloud.example/", line.server)
        assertFalse(line.canRetry)
        // It stays across a restart, until dismissed.
        val reopened = rig()
        advanceUntilIdle()
        assertEquals(1, reopened.state.value.cleanups.size)
        assertTrue(fake.polls.isEmpty())
    }

    @Test
    fun aCleanupIsSealedOnDiskBeforeTheServerIsAskedToDeleteIt(): TestResult = play {
        val asked = CompletableDeferred<Unit>()
        fake.onDelete = { asked.await() }
        var granted = false
        fake.onPoll = { if (granted) Poll.Granted(grant) else Poll.Pending }
        val nextcloud = rig()
        start(nextcloud)
        nextcloud.stopSignIn()
        runCurrent()
        granted = true
        testScheduler.advanceTimeBy(NextcloudLoginFlow.EVERY_MS + 1)
        // The server is being asked; the app password is already sealed on the list, so a close now loses nothing.
        assertEquals(listOf(grant), fake.deletes)
        val list = NextcloudCleanup(values, box)
        assertEquals("app-pass-123", list.read().single().appPassword?.let(list::open))
        assertNull(values.map[NextcloudWaiting.KEY])
        asked.complete(Unit)
        advanceUntilIdle()
        assertNull(values.map[NextcloudCleanup.KEY])
        assertTrue(nextcloud.state.value.cleanups.isEmpty())
    }

    @Test
    fun aWaitWhoseTimeRanOutWhileClosedSaysItWasLost(): TestResult = play {
        NextcloudWaiting(values, box).save(Started(home, "page", "poll-token"), WALL - 1)
        val nextcloud = rig()
        runCurrent()
        assertEquals(Nextcloud.Snapshot(Nextcloud.Phase.SignedOut("https://cloud.example/"), ended = Nextcloud.LOST), nextcloud.state.value)
        assertNull(values.map[NextcloudWaiting.KEY])
        assertTrue(fake.polls.isEmpty())
    }

    @Test
    fun aWaitWhoseTokenTheKeyStoreCanNoLongerOpenSaysItWasLost(): TestResult = play {
        NextcloudWaiting(values, InstallBox()).save(Started(home, "page", "poll-token"), WALL + 60_000L)
        val nextcloud = rig()
        runCurrent()
        assertEquals(Nextcloud.Snapshot(Nextcloud.Phase.SignedOut("https://cloud.example/"), ended = Nextcloud.LOST), nextcloud.state.value)
    }

    @Test
    fun aStartAnsweredAfterItWasStoppedIsDroppedAndNothingIsKept(): TestResult = play {
        val answer = CompletableDeferred<Started>()
        fake.onStart = { answer.await() }
        val nextcloud = rig()
        val start = async { nextcloud.startSignIn("cloud.example") }
        runCurrent()
        assertEquals(Nextcloud.Phase.Starting("https://cloud.example/"), nextcloud.state.value.phase)
        nextcloud.stopSignIn()
        runCurrent()
        assertEquals(Nextcloud.Start.Dropped, start.getCompleted())
        answer.complete(Started(home, "https://cloud.example/page", "poll-token"))
        advanceUntilIdle()
        assertEquals(Nextcloud.Phase.SignedOut("https://cloud.example/"), nextcloud.state.value.phase)
        assertNull(values.map[NextcloudWaiting.KEY])
        assertTrue(fake.polls.isEmpty())
    }

    @Test
    fun aStartThatFailsSaysWhy(): TestResult = play {
        val nextcloud = rig()
        assertTrue(start(nextcloud, "bad address with spaces") is Nextcloud.Start.Problem)
        fake.onStart = { throw NextcloudLoginFlow.HttpsOnly() }
        assertTrue("https://" in (start(nextcloud, "http://cloud.example") as Nextcloud.Start.Problem).line)
        fake.onStart = { throw NextcloudLoginFlow.NamedElsewhere("alias.example") }
        assertTrue("alias.example" in (start(nextcloud) as Nextcloud.Start.Problem).line)
        fake.onStart = { offline() }
        assertEquals(Nextcloud.Start.Problem(io.github.xerootg.gemstone.sources.ServerAddress.NO_HTTPS), start(nextcloud))
        assertNull(values.map[NextcloudWaiting.KEY])
    }

    @Test
    fun aGrantTheKeyStoreCannotSealIsDeletedAndSaysSo(): TestResult = play {
        val broken = object : SecretBox {
            override fun seal(plain: String): String = if (plain.startsWith("poll-token")) box.seal(plain) else throw IllegalStateException("key store unavailable")

            override fun open(sealed: String) = box.open(sealed)
        }
        fake.onPoll = { Poll.Granted(grant) }
        val nextcloud = rig(keys = broken)
        start(nextcloud)
        advanceUntilIdle()
        assertEquals(Nextcloud.NOT_SEALED, nextcloud.state.value.ended)
        assertEquals(listOf(grant), fake.deletes)
        assertNull(nextcloud.account.login())
        assertTrue(nextcloud.state.value.cleanups.isEmpty())
    }

    @Test
    fun anAppPasswordThatCanNoLongerBeOpenedCanOnlyBeRemovedByHand(): TestResult = play {
        val old = InstallBox()
        NextcloudCleanup(values, old).write(listOf(NextcloudCleanup.Entry("1", "https://cloud.example/", "sam", old.seal("old-pass"))))
        val nextcloud = rig()
        advanceUntilIdle()
        assertEquals(listOf(Nextcloud.Cleanup("1", "https://cloud.example/", canRetry = false)), nextcloud.state.value.cleanups)
        assertTrue(fake.deletes.isEmpty())
    }

    @Test
    fun anAppPasswordTurnedDownWhenReadSignsOutAndKeepsTheAddress(): TestResult = play {
        NextcloudAccount(values, box).save(NextcloudLogin(home, "sam", "old-pass"))
        fake.onDescribe = { throw NextcloudException(NextcloudException.Kind.SignedOut, 401) }
        val nextcloud = rig()
        nextcloud.refresh()
        advanceUntilIdle()
        assertEquals(Nextcloud.Snapshot(Nextcloud.Phase.SignedOut("https://cloud.example/", NextcloudAccount.SIGN_IN_AGAIN)), nextcloud.state.value)
    }

    @Test
    fun aFailedReadLeavesOneLineAndWhatWasKept(): TestResult = play {
        NextcloudAccount(values, box).save(NextcloudLogin(home, "sam", "pass"))
        fake.onDescribe = { throw NextcloudException(NextcloudException.Kind.Failed, 500) }
        val nextcloud = rig()
        nextcloud.refresh()
        advanceUntilIdle()
        assertTrue(nextcloud.state.value.phase is Nextcloud.Phase.SignedIn)
        assertEquals("nextcloud answered with an error; what is shown was read before", nextcloud.state.value.trouble)
    }

    @Test
    fun aReadThatEndsAfterASignOutLeavesNoLine(): TestResult = play {
        NextcloudAccount(values, box).save(NextcloudLogin(home, "sam", "pass"))
        val answer = CompletableDeferred<Pair<NextcloudUser, NextcloudCapabilities>>()
        fake.onDescribe = { answer.await() }
        val nextcloud = rig()
        nextcloud.refresh()
        runCurrent()
        nextcloud.signOut()
        runCurrent()
        answer.completeExceptionally(NextcloudException(NextcloudException.Kind.Offline))
        advanceUntilIdle()
        assertNull(nextcloud.state.value.trouble)
        assertEquals(Nextcloud.Phase.SignedOut("https://cloud.example/"), nextcloud.state.value.phase)
    }

    @Test
    fun aReadOfTheOldAccountEndingAfterANewSignInReadsTheNewOne(): TestResult = play {
        NextcloudAccount(values, box).save(NextcloudLogin(home, "old", "old-pass"))
        val old = CompletableDeferred<Pair<NextcloudUser, NextcloudCapabilities>>()
        fake.onDescribe = { if (it.loginName == "old") old.await() else NextcloudUser("sam", "Sam Example") to NextcloudCapabilities("31.0.4") }
        fake.onPoll = { Poll.Granted(grant) }
        val nextcloud = rig()
        nextcloud.refresh()
        runCurrent()
        // The new account is kept while the old one's read is still on its way.
        start(nextcloud)
        advanceUntilIdle()
        old.complete(NextcloudUser("old", "Old Name") to NextcloudCapabilities("30.0.0"))
        advanceUntilIdle()
        assertEquals(Nextcloud.Phase.SignedIn("https://cloud.example/", "sam@example.org", "Sam Example", "31.0.4"), nextcloud.state.value.phase)
    }

    @Test
    fun theWaitIsKeptOnDiskUntilTheGrantIsKept(): TestResult = play {
        val order = mutableListOf<String>()
        val file = object : KeyValues {
            override fun get(key: String) = values.get(key)

            override fun put(key: String, value: String?) {
                order += key + if (value == null) " cleared" else ""
                values.put(key, value)
            }
        }
        fake.onPoll = { Poll.Granted(grant) }
        val nextcloud = Nextcloud(
            NextcloudAccount(file, box), NextcloudWaiting(file, box), NextcloudCleanup(file, box),
            NextcloudClient(NextcloudCalls(OkHttpClient())), root,
            { testScheduler.currentTime }, { WALL + testScheduler.currentTime }, fake,
        )
        start(nextcloud)
        advanceUntilIdle()
        assertEquals(grant, nextcloud.account.login())
        assertTrue(order.indexOf(NextcloudAccount.KEY) < order.indexOf(NextcloudWaiting.KEY + " cleared"))
    }

    @Test
    fun anAppPasswordTheKeyStoreCanNoLongerOpenSaysTheKeyStoreWasReset(): TestResult = play {
        NextcloudAccount(values, InstallBox()).save(NextcloudLogin(home, "sam", "pass"))
        val nextcloud = rig()
        nextcloud.refresh()
        advanceUntilIdle()
        assertEquals(Nextcloud.Phase.SignedOut("https://cloud.example/", NextcloudAccount.KEYS_RESET), nextcloud.state.value.phase)
        assertTrue(fake.reads.isEmpty())
    }

    @Test
    fun signingOutDeletesTheAppPasswordAtTheServerAndHere(): TestResult = play {
        NextcloudAccount(values, box).save(NextcloudLogin(home, "sam", "pass-to-delete"))
        val nextcloud = rig()
        nextcloud.signOut()
        advanceUntilIdle()
        assertEquals(listOf(NextcloudLogin(home, "sam", "pass-to-delete")), fake.deletes)
        assertEquals(Nextcloud.Snapshot(Nextcloud.Phase.SignedOut("https://cloud.example/")), nextcloud.state.value)
        assertNull(values.map[NextcloudAccount.KEY])
        assertNull(values.map[NextcloudCleanup.KEY])
    }

    @Test
    fun anAppPasswordAlreadyGoneAtTheServerCountsAsDeleted(): TestResult = play {
        NextcloudAccount(values, box).save(NextcloudLogin(home, "sam", "pass"))
        fake.onDelete = { throw NextcloudException(NextcloudException.Kind.SignedOut, 401) }
        val nextcloud = rig()
        nextcloud.signOut()
        advanceUntilIdle()
        assertTrue(nextcloud.state.value.cleanups.isEmpty())
    }

    @Test
    fun waitsOnDiskLeaveOnlyByTheirOwnIdAndAnEarlierSingleWaitReadsAsOne(): TestResult = play {
        val kept = NextcloudWaiting(values, box)
        val token = kept.seal(Started(home, "page", "poll-token"))
        values.put(NextcloudWaiting.KEY, """{"server":"https://cloud.example/","page":"page","token":"$token","until":5}""")
        val earlier = kept.read().single() as NextcloudWaiting.Found.Resumable
        assertEquals("poll-token", earlier.started.token)
        assertFalse(earlier.draining)
        kept.save(Started("https://other.example/".toHttpUrl(), "page", "other-token"), 9, id = "b")
        kept.drain(earlier.id)
        kept.clear("missing")
        assertEquals(listOf(true, false), kept.read().map { it.draining })
        kept.clear(earlier.id)
        assertEquals(listOf("b"), kept.read().map { it.id })
        kept.collected("b")
        assertTrue(kept.read().single() is NextcloudWaiting.Found.Lost)
        kept.clear("b")
        assertNull(values.map[NextcloudWaiting.KEY])
    }

    private companion object {
        const val WALL = 1_800_000_000_000L
    }
}
