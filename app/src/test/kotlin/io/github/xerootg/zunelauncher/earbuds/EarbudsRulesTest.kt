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
        // In front, audio playing, everything granted: still nothing without the set.
        assertFalse(shouldScan(granted = true, bluetoothOn = true, counted = false, inFront = true, audioPlaying = true, resumePending = false))
    }

    @Test
    fun aConnectedSetIsListenedForOnlyInFrontOrWhileAudioPlays() {
        assertTrue(shouldScan(true, true, counted = true, inFront = true, audioPlaying = false, resumePending = false))
        assertTrue(shouldScan(true, true, counted = true, inFront = false, audioPlaying = true, resumePending = false))
        assertFalse(shouldScan(true, true, counted = true, inFront = false, audioPlaying = false, resumePending = false))
    }

    @Test
    fun aPauseWaitingToResumeKeepsListening() {
        assertTrue(shouldScan(true, true, counted = true, inFront = false, audioPlaying = false, resumePending = true))
    }

    @Test
    fun nothingScansWithoutPermissionOrBluetooth() {
        assertFalse(shouldScan(granted = false, bluetoothOn = true, counted = true, inFront = true, audioPlaying = true, resumePending = false))
        assertFalse(shouldScan(granted = true, bluetoothOn = false, counted = true, inFront = true, audioPlaying = true, resumePending = false))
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
        val heard = listOf(Heard(ours, -60, 1_000), Heard(louder, -40, 1_000))
        assertEquals(ours, pick(heard, EarbudModel.AirPodsPro2, 2_000))
        // With no model known yet, the strongest.
        assertEquals(louder, pick(heard, null, 2_000))
    }

    @Test
    fun aWronglyRememberedModelGivesWay() {
        val other = Broadcast(EarbudModel.AirPods3)
        assertEquals(other, pick(listOf(Heard(other, -50, 0)), EarbudModel.AirPodsPro2, 0))
    }

    @Test
    fun staleAndFaintBroadcastsAreNotPicked() {
        val b = Broadcast(EarbudModel.AirPodsPro2)
        assertNull(pick(listOf(Heard(b, -50, 0)), null, FreshMs + 1))
        assertNull(pick(listOf(Heard(b, MinRssi - 1, 0)), null, 0))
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

    /** Hears [worn] twice in a row, as a reading needs before it counts, and gives the last answer. */
    private fun EarPause.steady(worn: Set<Part>, playing: Boolean, enabled: Boolean = true): EarAction {
        onWorn(worn, playing, enabled)
        return onWorn(worn, playing, enabled)
    }

    @Test
    fun aBudComingOutPausesAndGoingBackResumes() {
        val rule = EarPause()
        assertEquals(EarAction.Nothing, rule.steady(both, playing = true))
        assertEquals(EarAction.Pause, rule.steady(left, playing = true))
        assertTrue(rule.resumePending)
        assertEquals(EarAction.Resume, rule.steady(both, playing = false))
        assertFalse(rule.resumePending)
    }

    @Test
    fun aSingleStrayReadingDoesNothing() {
        val rule = EarPause()
        rule.steady(both, playing = true)
        assertEquals(EarAction.Nothing, rule.onWorn(left, playing = true, enabled = true))
        assertEquals(EarAction.Nothing, rule.onWorn(both, playing = true, enabled = true))
        assertEquals(EarAction.Nothing, rule.onWorn(both, playing = true, enabled = true))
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
        assertFalse(rule.resumePending)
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
        assertEquals(EarAction.Nothing, rule.onWorn(null, playing = true, enabled = true))
        assertEquals(EarAction.Nothing, rule.onWorn(null, playing = true, enabled = true))
    }
}
