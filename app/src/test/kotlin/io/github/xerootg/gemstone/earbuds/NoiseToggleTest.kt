package io.github.xerootg.gemstone.earbuds

import io.github.xerootg.gemstone.earbuds.capod.BudSetting
import io.github.xerootg.gemstone.earbuds.capod.EarbudModel
import io.github.xerootg.gemstone.earbuds.capod.ListeningMode
import io.github.xerootg.gemstone.earbuds.capod.ListeningMode.Adaptive
import io.github.xerootg.gemstone.earbuds.capod.ListeningMode.NoiseCancelling
import io.github.xerootg.gemstone.earbuds.capod.ListeningMode.Off
import io.github.xerootg.gemstone.earbuds.capod.ListeningMode.Transparency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NoiseToggleTest {
    private val sdk = 37
    private val granted = EarbudsAccess.Granted

    private fun cycleOf(vararg modes: ListeningMode) = modes.fold(0) { mask, mode -> mask or BudSetting.cycleBit(mode) }

    private fun open(mode: ListeningMode?, settings: Map<BudSetting, Int> = emptyMap(), inEar: Boolean? = true) =
        LinkState.Open(mode = mode, settings = settings, anyInEar = inEar)

    @Test
    fun theChosenCycleIsFollowedInOrder() {
        val settings = mapOf(BudSetting.ModeCycle to cycleOf(Off, NoiseCancelling, Transparency))
        val cycle = noiseCycle(EarbudModel.AirPodsPro2, open(null, settings))
        assertEquals(listOf(Off, NoiseCancelling, Transparency), cycle)
        assertEquals(Transparency, nextMode(NoiseCancelling, cycle))
        assertEquals(Off, nextMode(Transparency, cycle))
        assertEquals(NoiseCancelling, nextMode(Off, cycle))
    }

    @Test
    fun anUnknownCycleIsTheOneSetsComeWith() {
        // As the earbuds page shows it: noise cancelling, transparency and adaptive, kept to the model.
        assertEquals(listOf(NoiseCancelling, Transparency, Adaptive), noiseCycle(EarbudModel.AirPodsPro2, open(null)))
        assertEquals(listOf(NoiseCancelling, Transparency), noiseCycle(EarbudModel.AirPodsPro, open(null)))
    }

    @Test
    fun withoutACycleSettingEveryModeTheSetHasStandsIn() {
        assertEquals(listOf(Off, NoiseCancelling), noiseCycle(EarbudModel.BeatsStudio3, open(null)))
        // A model without a cycle setting has nothing chosen to follow.
        assertEquals(listOf(Off, NoiseCancelling, Transparency), noiseCycle(EarbudModel.BeatsStudioPro, open(null, mapOf(BudSetting.ModeCycle to cycleOf(Off, NoiseCancelling)))))
        // A set not yet recognised is taken to have the plain three.
        assertEquals(listOf(Off, NoiseCancelling, Transparency), noiseCycle(null, open(null)))
        assertEquals(listOf(NoiseCancelling, Transparency), noiseCycle(null, open(null, mapOf(BudSetting.AllowOff to 0))))
    }

    @Test
    fun offIsLeftOutWhileTheSetLeavesItOut() {
        assertEquals(listOf(NoiseCancelling, Transparency, Adaptive), noiseCycle(EarbudModel.AirPodsPro2, open(null, mapOf(BudSetting.AllowOff to 0))))
        val settings = mapOf(BudSetting.AllowOff to 0, BudSetting.ModeCycle to cycleOf(Off, NoiseCancelling, Adaptive))
        assertEquals(listOf(NoiseCancelling, Adaptive), noiseCycle(EarbudModel.AirPodsPro2, open(null, settings)))
    }

    @Test
    fun aChosenCycleKeepsToTheModesTheModelHas() {
        val settings = mapOf(BudSetting.ModeCycle to cycleOf(NoiseCancelling, Adaptive))
        // The model has no adaptive, so one mode would be left: every mode it has stands in.
        assertEquals(listOf(Off, NoiseCancelling, Transparency), noiseCycle(EarbudModel.AirPodsPro, open(null, settings)))
    }

    @Test
    fun aModeMissingFromTheCycleMovesToTheNextOneInIt() {
        val cycle = listOf(NoiseCancelling, Adaptive)
        assertEquals(Adaptive, nextMode(Transparency, cycle))
        assertEquals(NoiseCancelling, nextMode(Off, cycle))
        assertEquals(NoiseCancelling, nextMode(Adaptive, cycle))
        assertNull(nextMode(NoiseCancelling, listOf(NoiseCancelling)))
        assertNull(nextMode(Off, emptyList()))
    }

    @Test
    fun nothingIsShownWithoutAConnectedSet() {
        assertNull(noiseToggle(false, granted, EarbudModel.AirPodsPro2, open(NoiseCancelling), sdk))
        assertNull(noiseToggle(true, EarbudsAccess.BluetoothOff, EarbudModel.AirPodsPro2, open(NoiseCancelling), sdk))
    }

    @Test
    fun nothingIsShownUntilTheSetSaysItsMode() {
        assertNull(noiseToggle(true, granted, EarbudModel.AirPodsPro2, LinkState.Closed, sdk))
        assertNull(noiseToggle(true, granted, EarbudModel.AirPodsPro2, LinkState.Opening, sdk))
        assertNull(noiseToggle(true, granted, EarbudModel.AirPodsPro2, LinkState.Failed(LinkFailure.NoAnswer), sdk))
        assertNull(noiseToggle(true, granted, EarbudModel.AirPodsPro2, open(null), sdk))
        // A model with no noise control never shows one.
        assertNull(noiseToggle(true, granted, EarbudModel.AirPods2, open(Off), sdk))
        // Nor does a set left with one mode to go to, as a cancel-only headset with off left out.
        assertNull(noiseToggle(true, granted, EarbudModel.BeatsStudio3, open(NoiseCancelling, mapOf(BudSetting.AllowOff to 0)), sdk))
        // Even while it still reports the mode left out.
        assertNull(noiseToggle(true, granted, EarbudModel.BeatsStudio3, open(Off, mapOf(BudSetting.AllowOff to 0)), sdk))
    }

    @Test
    fun aConnectedSetThatSaidItsModeShowsIt() {
        val toggle = noiseToggle(true, granted, EarbudModel.AirPodsPro2, open(Transparency), sdk)
        assertEquals(NoiseToggle(Transparency, Adaptive, null), toggle)
        // A set not yet recognised still shows the mode it reports.
        assertEquals(NoiseCancelling, noiseToggle(true, granted, null, open(NoiseCancelling), sdk)?.mode)
    }

    @Test
    fun aSetNotWornIsGreyedWithTheReason() {
        val buds = noiseToggle(true, granted, EarbudModel.AirPodsPro2, open(NoiseCancelling, inEar = false), sdk)
        assertEquals("put an earbud in to change noise control.", buds?.blocked)
        val headset = noiseToggle(true, granted, EarbudModel.AirPodsMax, open(NoiseCancelling, inEar = false), sdk)
        assertEquals("put the headphones on to change noise control.", headset?.blocked)
        assertNull(tapMode(null, buds!!, 0L))
    }

    @Test
    fun tapsWhileOneIsInFlightAreIgnored() {
        val toggle = NoiseToggle(NoiseCancelling, Transparency, null)
        val first = tapMode(null, toggle, 1_000L)
        assertEquals(ModeTap(Transparency, NoiseCancelling, 1_000L), first)
        assertNull(tapMode(first, toggle, 1_500L))
        assertEquals(Transparency, shownMode(first, NoiseCancelling, 1_500L))
    }

    @Test
    fun aTapTheSetTookLetsTheNextOneThrough() {
        val first = ModeTap(Transparency, NoiseCancelling, 1_000L)
        assertEquals(Transparency, shownMode(first, Transparency, 1_200L))
        val after = NoiseToggle(Transparency, Adaptive, null)
        assertEquals(ModeTap(Adaptive, Transparency, 1_200L), tapMode(first, after, 1_200L))
    }

    @Test
    fun aRefusedTapGoesBackToTheReportedModeOnceTheWaitRunsOut() {
        val first = ModeTap(Transparency, NoiseCancelling, 1_000L)
        val waited = 1_000L + ModeTapWaitMs
        assertEquals(NoiseCancelling, shownMode(first, NoiseCancelling, waited))
        assertNotNull(tapMode(first, NoiseToggle(NoiseCancelling, Transparency, null), waited))
    }

    @Test
    fun aChangeOnTheStemOrADroppedConnectionSettlesTheTap() {
        val first = ModeTap(Transparency, NoiseCancelling, 1_000L)
        assertEquals(Off, shownMode(first, Off, 1_100L))
        assertEquals(true, first.settled(null, 1_100L))
    }

    @Test
    fun theLabelSaysWhatATapDoesAndTheStateNamesTheMode() {
        val toggle = NoiseToggle(NoiseCancelling, Transparency, null)
        assertEquals("noise control; tap for transparency", noiseToggleLabel(toggle))
        assertEquals("noise control; put an earbud in to change noise control.", noiseToggleLabel(toggle.copy(blocked = "put an earbud in to change noise control.")))
        assertEquals("noise cancelling", noiseToggleState(NoiseCancelling, changing = false))
        assertEquals("changing to transparency", noiseToggleState(Transparency, changing = true))
    }

    @Test
    fun roomForTheControlIsKeptForAConnectedSetThatMayOfferIt() {
        // Before the set has said which mode it is in, so the page can settle its layout early.
        assertEquals(true, noiseSetConnected(present = true, granted, EarbudModel.AirPodsPro2))
        assertEquals(true, noiseSetConnected(present = true, granted, null))
        assertEquals(false, noiseSetConnected(present = true, granted, EarbudModel.AirPods3))
        assertEquals(false, noiseSetConnected(present = false, granted, EarbudModel.AirPodsPro2))
        assertEquals(false, noiseSetConnected(present = true, EarbudsAccess.NotGranted, EarbudModel.AirPodsPro2))
    }

    @Test
    fun theControlFadesInAndOutOverEightFrames() {
        assertEquals(8, NoiseToggleFade)
    }
}
