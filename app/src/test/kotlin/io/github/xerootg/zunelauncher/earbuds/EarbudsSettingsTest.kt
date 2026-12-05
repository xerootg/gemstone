package io.github.xerootg.zunelauncher.earbuds

import io.github.xerootg.zunelauncher.earbuds.capod.BudSetting
import io.github.xerootg.zunelauncher.earbuds.capod.EarbudModel
import io.github.xerootg.zunelauncher.earbuds.capod.ListeningMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EarbudsSettingsTest {
    private val granted = EarbudsAccess.Granted
    private val sdk = ChannelSdk
    private val everything = BudSetting.entries.associateWith { if (it == BudSetting.ModeCycle) 0x0E else 1 }
    private val ready = LinkState.Open(mode = ListeningMode.Adaptive, settings = everything, anyInEar = true)

    private fun groups(model: EarbudModel?, link: LinkState = ready, connected: Boolean = true, sdk: Int = this.sdk) =
        settingGroups(model, granted, connected, link, sdk).associateBy { it.setting }

    @Test
    fun eachModelOffersTheSettingsItTakes() {
        assertEquals(BudSetting.entries.toSet() - BudSetting.ChargeLimit, groups(EarbudModel.AirPodsPro2).keys)
        assertEquals(BudSetting.entries.toSet(), groups(EarbudModel.AirPodsPro3).keys)
        assertEquals(setOf(BudSetting.Microphone), groups(EarbudModel.AirPods2).keys)
        assertEquals(setOf(BudSetting.ToneVolume, BudSetting.CallControls), groups(EarbudModel.Beats360).keys)
        assertTrue(groups(EarbudModel.BeatsSolo3).isEmpty())
        // Nothing says what a set not yet recognised takes.
        assertTrue(groups(null).isEmpty())
    }

    @Test
    fun theSetsReportIsMarkedAndAllElseCanBeChosen() {
        val g = groups(EarbudModel.AirPodsPro2)
        val conversation = g.getValue(BudSetting.ConversationAwareness).rows
        assertEquals(listOf(true, false), conversation.map { it.current })
        assertTrue(conversation.all { it.blocked == null })
    }

    @Test
    fun aSettingTheSetHasNotReportedIsGreyedAndNothingLooksChosen() {
        val g = groups(EarbudModel.AirPodsPro2, ready.copy(settings = everything - BudSetting.PressSpeed))
        val rows = g.getValue(BudSetting.PressSpeed).rows
        assertTrue(rows.all { it.current == null && it.blocked == "the earbuds have not said how this is set." })
    }

    @Test
    fun anOldPhoneOrAFailedConnectionGreysEverySettingWithOneLine() {
        val old = groups(EarbudModel.AirPodsPro2, sdk = ChannelSdk - 1).values.flatMap { it.rows }.map { it.blocked }.toSet()
        assertEquals(setOf(failureLine(LinkFailure.PhoneCannot, ChannelSdk - 1)), old)
        val failed = groups(EarbudModel.AirPodsPro2, LinkState.Failed(LinkFailure.PhoneCannot)).values.flatMap { it.rows }.map { it.blocked }.toSet()
        assertEquals(setOf(failureLine(LinkFailure.PhoneCannot, sdk)), failed)
    }

    @Test
    fun outOfTheEarOnlyTheChargeLimitCanBeChanged() {
        val g = groups(EarbudModel.AirPodsPro3, ready.copy(anyInEar = false))
        assertTrue(g.getValue(BudSetting.ChargeLimit).rows.all { it.blocked == null })
        assertTrue(g.getValue(BudSetting.SleepDetection).rows.all { it.blocked == "put an earbud in to change this." })
        assertTrue(groups(EarbudModel.AirPodsMax, ready.copy(anyInEar = false)).getValue(BudSetting.PressSpeed).rows.all { it.blocked == "put the headphones on to change this." })
    }

    @Test
    fun adaptiveStrengthWorksOnlyInAdaptiveMode() {
        val rows = groups(EarbudModel.AirPodsPro2, ready.copy(mode = ListeningMode.NoiseCancelling)).getValue(BudSetting.AdaptiveStrength).rows
        assertTrue(rows.all { it.blocked == "works in adaptive mode. choose adaptive above to change it." })
        assertTrue(groups(EarbudModel.AirPodsPro2).getValue(BudSetting.AdaptiveStrength).rows.all { it.blocked == null })
    }

    @Test
    fun aLevelBetweenTheChoicesIsSaid() {
        val group = groups(EarbudModel.AirPodsPro2, ready.copy(settings = everything + (BudSetting.ToneVolume to 64))).getValue(BudSetting.ToneVolume)
        assertTrue(group.rows.none { it.current == true })
        assertEquals("now set between these, at 64 in a hundred.", betweenLine(group, 64))
        assertNull(betweenLine(groups(EarbudModel.AirPodsPro2, ready.copy(settings = everything + (BudSetting.ToneVolume to 50))).getValue(BudSetting.ToneVolume), 50))
    }

    @Test
    fun theModeCycleKeepsTwoModesAndOnlyThoseTheModelHas() {
        // Noise cancelling and transparency in the cycle, off and adaptive out.
        val pro = groups(EarbudModel.AirPodsPro, ready.copy(settings = mapOf(BudSetting.ModeCycle to 0x06, BudSetting.AllowOff to 1))).getValue(BudSetting.ModeCycle).rows.associateBy { it.label }
        assertEquals("at least two modes stay in the cycle.", pro.getValue("noise cancelling").blocked)
        assertEquals("not on these earbuds.", pro.getValue("adaptive").blocked)
        assertNull(pro.getValue("off").blocked)
        // A tap sends the cycle with that mode added.
        assertEquals(listOf(BudSetting.ModeCycle to 0x07), changes(EarbudModel.AirPodsPro, BudSetting.ModeCycle, pro.getValue("off").value, mapOf(BudSetting.ModeCycle to 0x06)))
        assertEquals(listOf(false, true, true, false), pro.values.map { it.current })
    }

    @Test
    fun offJoinsTheCycleOnlyWhileOffIsAllowed() {
        val rows = groups(EarbudModel.AirPodsPro2, ready.copy(settings = mapOf(BudSetting.ModeCycle to 0x0E, BudSetting.AllowOff to 0))).getValue(BudSetting.ModeCycle).rows
        assertEquals("turn on \"off among the modes\" first.", rows.first { it.label == "off" }.blocked)
        // With three in the cycle, any one may leave it.
        assertTrue(rows.filter { it.label != "off" }.all { it.blocked == null })
    }

    @Test
    fun theNoiseControlOffRowSaysWhereToAllowIt() {
        val off = modeRows(EarbudModel.AirPodsPro2, granted, true, ready.copy(settings = mapOf(BudSetting.AllowOff to 0)), sdk).first { it.mode == ListeningMode.Off }
        assertTrue(off.blocked!!.contains("off among the modes"))
    }

    @Test
    fun theSettingsSetsNeverReportCanStillBeUsed() {
        // Sets never say how the mode cycle, "off among the modes" or adaptive strength stand.
        val silent = ready.copy(settings = everything - BudSetting.ModeCycle - BudSetting.AllowOff - BudSetting.AdaptiveStrength)
        val g = groups(EarbudModel.AirPodsPro2, silent)
        // The cycle shows its default: noise cancelling, transparency and adaptive, not off.
        val cycle = g.getValue(BudSetting.ModeCycle).rows
        assertEquals(listOf(false, true, true, true), cycle.map { it.current })
        assertTrue(cycle.all { it.blocked == null })
        // Off counts as allowed, and neither it nor the strength marks a choice it does not know.
        for (setting in listOf(BudSetting.AllowOff, BudSetting.AdaptiveStrength)) {
            assertTrue(g.getValue(setting).rows.all { it.blocked == null && it.current == null })
        }
    }

    @Test
    fun quickTapsOnTheCycleBuildOnEachOther() {
        // Each tap is worked out from what the link holds then, which the first tap has changed.
        val first = changes(EarbudModel.AirPodsPro2, BudSetting.ModeCycle, BudSetting.cycleBit(ListeningMode.Off), emptyMap())
        assertEquals(listOf(BudSetting.ModeCycle to 0x0F), first)
        val second = changes(EarbudModel.AirPodsPro2, BudSetting.ModeCycle, BudSetting.cycleBit(ListeningMode.Adaptive), first.toMap())
        assertEquals(listOf(BudSetting.ModeCycle to 0x07), second)
    }

    @Test
    fun turningOffOutOfTheModesStrikesItFromTheCycleFirst() {
        val pro2 = EarbudModel.AirPodsPro2
        assertEquals(
            listOf(BudSetting.ModeCycle to 0x06, BudSetting.AllowOff to 0),
            changes(pro2, BudSetting.AllowOff, 0, mapOf(BudSetting.ModeCycle to 0x07)),
        )
        // With no cycle sent yet, struck from the default.
        assertEquals(listOf(BudSetting.ModeCycle to 0x0E, BudSetting.AllowOff to 0), changes(pro2, BudSetting.AllowOff, 0, emptyMap()))
        // Turning it on is the one message.
        assertEquals(listOf(BudSetting.AllowOff to 1), changes(pro2, BudSetting.AllowOff, 1, emptyMap()))
    }
}
