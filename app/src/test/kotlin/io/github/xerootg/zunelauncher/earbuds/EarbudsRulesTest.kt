package io.github.xerootg.zunelauncher.earbuds

import io.github.xerootg.zunelauncher.earbuds.capod.Battery
import io.github.xerootg.zunelauncher.earbuds.capod.Broadcast
import io.github.xerootg.zunelauncher.earbuds.capod.EarbudModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EarbudsRulesTest {
    private val both = setOf(Part.Left, Part.Right)
    private val left = setOf(Part.Left)

    @Test
    fun nothingScansWithoutASupportedSetConnected() {
        // In front, own playback watched, everything granted: still nothing without the set.
        assertFalse(shouldScan(granted = true, bluetoothOn = true, counted = false, inFront = true, pauseWatching = true, resumePending = false))
    }

    @Test
    fun aConnectedSetIsListenedForOnlyInFrontOrWhileThePauseHasPlaybackToWatch() {
        assertTrue(shouldScan(true, true, counted = true, inFront = true, pauseWatching = false, resumePending = false))
        assertTrue(shouldScan(true, true, counted = true, inFront = false, pauseWatching = true, resumePending = false))
        assertFalse(shouldScan(true, true, counted = true, inFront = false, pauseWatching = false, resumePending = false))
    }

    @Test
    fun aPauseWaitingToResumeKeepsListening() {
        assertTrue(shouldScan(true, true, counted = true, inFront = false, pauseWatching = false, resumePending = true))
    }

    @Test
    fun nothingScansWithoutPermissionOrBluetooth() {
        assertFalse(shouldScan(granted = false, bluetoothOn = true, counted = true, inFront = true, pauseWatching = true, resumePending = false))
        assertFalse(shouldScan(granted = true, bluetoothOn = false, counted = true, inFront = true, pauseWatching = true, resumePending = false))
    }

    @Test
    fun aSetCountsForAMinuteAfterItDisconnects() {
        assertTrue(counted(connected = true, lastConnectedMs = null, nowMs = 0))
        assertFalse(counted(connected = false, lastConnectedMs = null, nowMs = 0))
        assertTrue(counted(connected = false, lastConnectedMs = 1_000, nowMs = 1_000 + LingerMs - 1))
        assertFalse(counted(connected = false, lastConnectedMs = 1_000, nowMs = 1_000 + LingerMs))
    }

    @Test
    fun theStrongestFreshBroadcastOfTheKnownModelIsPicked() {
        val ours = Broadcast(EarbudModel.AirPodsPro2, left = Battery(50, false))
        val louder = Broadcast(EarbudModel.AirPods3, left = Battery(90, false))
        val heard = listOf(Heard("a", ours, -60, 1_000), Heard("b", louder, -40, 1_000))
        assertEquals(ours, pick(heard, EarbudModel.AirPodsPro2, null, 2_000)?.broadcast)
        // With no model known yet, the strongest.
        assertEquals(louder, pick(heard, null, null, 2_000)?.broadcast)
    }

    @Test
    fun theChosenSendersNewestBroadcastIsTakenOverItsOlderStrongerOne() {
        val before = Broadcast(EarbudModel.AirPodsPro2, leftInEar = true, rightInEar = true)
        val now = Broadcast(EarbudModel.AirPodsPro2, leftInEar = true, rightInEar = false)
        val heard = listOf(Heard("a", before, -45, 1_000), Heard("a", now, -60, 3_000))
        assertEquals(now, pick(heard, EarbudModel.AirPodsPro2, null, 4_000)?.broadcast)
    }

    @Test
    fun theCurrentSenderIsKeptWhileItIsHeard() {
        val ours = Broadcast(EarbudModel.AirPodsPro2, left = Battery(50, false))
        val neighbour = Broadcast(EarbudModel.AirPodsPro2, left = Battery(90, false))
        val heard = listOf(Heard("a", ours, -70, 1_000), Heard("b", neighbour, -40, 1_500))
        assertEquals(ours, pick(heard, EarbudModel.AirPodsPro2, "a", 2_000)?.broadcast)
        // Once the current one is no longer heard, the strongest takes over.
        assertEquals(neighbour, pick(heard, EarbudModel.AirPodsPro2, "a", 1_000 + FreshMs + 1)?.broadcast)
    }

    @Test
    fun withTheKeyTheSetsOwnBroadcastWinsOverAnyNeighbourHoweverFaint() {
        val ours = Broadcast(EarbudModel.AirPodsPro2, left = Battery(57, false))
        val neighbour = Broadcast(EarbudModel.AirPodsPro2, left = Battery(90, false))
        val heard = listOf(Heard("b", neighbour, -40, 1_000), Heard("a", ours, MinRssi - 10, 1_200, own = true), Heard("b", neighbour, -40, 1_500))
        // Even with the neighbour already chosen.
        assertEquals(ours, pick(heard, EarbudModel.AirPodsPro2, "b", 2_000, hasIdentity = true)?.broadcast)
    }

    @Test
    fun withTheKeyAStrangerAloneIsNeverPicked() {
        // A louder set of the same model, and the own set gone quiet: nothing stands for the set,
        // so nothing reaches the batteries or the ear rule that pauses.
        val neighbour = Broadcast(EarbudModel.AirPodsPro2, left = Battery(90, false), leftInEar = false, rightInEar = false)
        val ours = Broadcast(EarbudModel.AirPodsPro2, left = Battery(57, false))
        assertNull(pick(listOf(Heard("b", neighbour, -40, 1_000)), EarbudModel.AirPodsPro2, null, 1_000, hasIdentity = true))
        val heard = listOf(Heard("a", ours, -60, 1_000, own = true), Heard("b", neighbour, -40, 1_500))
        assertNull(pick(heard, EarbudModel.AirPodsPro2, "a", 1_000 + FreshMs + 1, hasIdentity = true))
        // Without the key the strongest of the model is taken, as before.
        assertEquals(neighbour, pick(listOf(Heard("b", neighbour, -40, 1_000)), EarbudModel.AirPodsPro2, null, 1_000)?.broadcast)
    }

    @Test
    fun aWronglyRememberedModelGivesWay() {
        val other = Broadcast(EarbudModel.AirPods3)
        assertEquals(other, pick(listOf(Heard("a", other, -50, 0)), EarbudModel.AirPodsPro2, null, 0)?.broadcast)
    }

    @Test
    fun staleAndFaintBroadcastsAreNotPicked() {
        val b = Broadcast(EarbudModel.AirPodsPro2)
        assertNull(pick(listOf(Heard("a", b, -50, 0)), null, null, FreshMs + 1))
        assertNull(pick(listOf(Heard("a", b, MinRssi - 1, 0)), null, null, 0))
    }

    @Test
    fun theCaseReadingIsKeptWhileTheBudsAreOut() {
        val inCase = Broadcast(EarbudModel.AirPodsPro2, case = Battery(60, false))
        val inEar = Broadcast(EarbudModel.AirPodsPro2, left = Battery(80, false))
        assertEquals(Battery(60, false), keepCase(inCase, inEar).case)
        assertNull(keepCase(inCase, inEar.copy(model = EarbudModel.AirPods3)).case)
    }

    @Test
    fun wornReadsBudsAndHeadsets() {
        assertEquals(left, worn(Broadcast(EarbudModel.AirPodsPro2, leftInEar = true, rightInEar = false)))
        assertEquals(setOf(Part.Headset), worn(Broadcast(EarbudModel.AirPodsMax, worn = true)))
        assertNull(worn(Broadcast(null)))
    }

    /** Hears [worn] twice in a row at [nowMs], as a reading needs before it counts, and gives the last answer. */
    private fun EarPause.steady(worn: Set<Part>, playing: Boolean, enabled: Boolean = true, attached: Boolean = true, nowMs: Long = 0): EarAction {
        onWorn(worn, playing, enabled, attached, nowMs)
        return onWorn(worn, playing, enabled, attached, nowMs)
    }

    private fun EarPause.once(worn: Set<Part>?, playing: Boolean) = onWorn(worn, playing, enabled = true, attached = true, nowMs = 0)

    @Test
    fun aBudComingOutPausesAndGoingBackResumes() {
        val rule = EarPause()
        assertEquals(EarAction.Nothing, rule.steady(both, playing = true))
        assertEquals(EarAction.Pause, rule.steady(left, playing = true))
        assertTrue(rule.resumePending(0))
        assertEquals(EarAction.Resume, rule.steady(both, playing = false))
        assertFalse(rule.resumePending(0))
    }

    @Test
    fun aSingleStrayReadingDoesNothing() {
        val rule = EarPause()
        rule.steady(both, playing = true)
        assertEquals(EarAction.Nothing, rule.once(left, playing = true))
        assertEquals(EarAction.Nothing, rule.once(both, playing = true))
        assertEquals(EarAction.Nothing, rule.once(both, playing = true))
    }

    @Test
    fun nothingHappensWhileOff() {
        val rule = EarPause()
        rule.steady(both, playing = true, enabled = false)
        assertEquals(EarAction.Nothing, rule.steady(left, playing = true, enabled = false))
    }

    @Test
    fun nothingPausesWhileNothingPlays() {
        val rule = EarPause()
        rule.steady(both, playing = false)
        assertEquals(EarAction.Nothing, rule.steady(left, playing = false))
        assertEquals(EarAction.Nothing, rule.steady(both, playing = false))
    }

    @Test
    fun playingAgainByOtherMeansIsNotResumedOver() {
        val rule = EarPause()
        rule.onPlaying(true)
        rule.steady(both, playing = true)
        rule.steady(left, playing = true)
        rule.onPlaying(false)
        // The owner starts it again by hand before putting the bud back.
        rule.onPlaying(true)
        assertFalse(rule.resumePending(0))
        assertEquals(EarAction.Nothing, rule.steady(both, playing = false))
    }

    @Test
    fun bothOutThenOnlyOneBackDoesNotResume() {
        val rule = EarPause()
        rule.steady(both, playing = true)
        assertEquals(EarAction.Pause, rule.steady(left, playing = true))
        assertEquals(EarAction.Nothing, rule.steady(emptySet(), playing = false))
        assertEquals(EarAction.Nothing, rule.steady(left, playing = false))
        assertEquals(EarAction.Resume, rule.steady(both, playing = false))
    }

    @Test
    fun aHeadsetTakenOffPausesAndPutOnResumes() {
        val rule = EarPause()
        val on = setOf(Part.Headset)
        rule.steady(on, playing = true)
        assertEquals(EarAction.Pause, rule.steady(emptySet(), playing = true))
        assertEquals(EarAction.Resume, rule.steady(on, playing = false))
    }

    @Test
    fun anUnknownReadingChangesNothing() {
        val rule = EarPause()
        rule.steady(both, playing = true)
        assertEquals(EarAction.Nothing, rule.once(null, playing = true))
        assertEquals(EarAction.Nothing, rule.once(null, playing = true))
    }

    @Test
    fun nothingResumesOnceTheSetHasDisconnected() {
        val rule = EarPause()
        rule.steady(both, playing = true)
        assertEquals(EarAction.Pause, rule.steady(left, playing = true))
        // Disconnected but still counted: buds seen in the ear again must not play through the speaker.
        assertEquals(EarAction.Nothing, rule.steady(both, playing = false, attached = false))
        assertFalse(rule.resumePending(0))
        assertEquals(EarAction.Nothing, rule.steady(both, playing = false))
    }

    @Test
    fun aPauseIsLetGoAfterAWhile() {
        val rule = EarPause()
        rule.steady(both, playing = true)
        assertEquals(EarAction.Pause, rule.steady(left, playing = true, nowMs = 1_000))
        assertTrue(rule.resumePending(1_000 + ResumeMs - 1))
        assertFalse(rule.resumePending(1_000 + ResumeMs))
        assertEquals(EarAction.Nothing, rule.steady(both, playing = false, nowMs = 1_000 + ResumeMs))
    }

    @Test
    fun anotherAppPlayingLetsTheResumeGo() {
        val rule = EarPause()
        rule.steady(both, playing = true)
        assertEquals(EarAction.Pause, rule.steady(left, playing = true))
        rule.letGo()
        assertEquals(EarAction.Nothing, rule.steady(both, playing = false))
    }

    @Test
    fun theSetsBroadcastsCountAsUnrecognisedOnlyAfterAWholeWindowOfStrangers() {
        var since: Long? = null
        since = unmatchedSince(since, own = false, rssi = -60, nowMs = 1_000)
        assertEquals(1_000L, since)
        // A faint stranger neither starts nor ends the run.
        assertNull(unmatchedSince(null, own = false, rssi = MinRssi - 1, nowMs = 1_500))
        since = unmatchedSince(since, own = false, rssi = MinRssi - 1, nowMs = 2_000)
        assertFalse(unrecognisedFor(since, 1_000 + FreshMs - 1))
        assertTrue(unrecognisedFor(since, 1_000 + FreshMs))
        // One of its own, however faint, ends it.
        assertNull(unmatchedSince(since, own = true, rssi = -100, nowMs = 20_000))
        assertFalse(unrecognisedFor(null, 50_000))
    }

    @Test
    fun theScanLineNamesEveryInputAndNothingElse() {
        assertEquals(
            "listen=false granted=true bluetoothOn=true audioProfiles=2 audioDevices=1 setConnected=true counted=true inFront=false pauseWatching=false resumePending=false",
            scanLine(listen = false, granted = true, bluetoothOn = true, audioProfiles = 2, audioDevices = 1, connected = true, counted = true, front = false, watching = false, resumePending = false),
        )
    }
}
