package io.github.xerootg.gemstone.earbuds

import androidx.compose.ui.graphics.Color
import io.github.xerootg.gemstone.earbuds.capod.AapEvent
import io.github.xerootg.gemstone.earbuds.capod.Battery
import io.github.xerootg.gemstone.earbuds.capod.Broadcast
import io.github.xerootg.gemstone.earbuds.capod.BudSetting
import io.github.xerootg.gemstone.earbuds.capod.EarbudModel
import io.github.xerootg.gemstone.earbuds.capod.ListeningMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EarbudsControlsTest {
    private val granted = EarbudsAccess.Granted
    private val sdk = 37
    private val ready = LinkState.Open(mode = ListeningMode.NoiseCancelling, settings = mapOf(BudSetting.AllowOff to 1), anyInEar = true)

    private fun rows(model: EarbudModel?, link: LinkState = ready, connected: Boolean = true, access: EarbudsAccess = granted) =
        modeRows(model, access, connected, link, sdk).associateBy { it.mode }

    @Test
    fun allFourRowsStayInOrder() {
        assertEquals(ListeningMode.entries, modeRows(EarbudModel.AirPods2, granted, false, LinkState.Closed, sdk).map { it.mode })
    }

    @Test
    fun aModelWithAdaptiveOffersAllFour() {
        val r = rows(EarbudModel.AirPodsPro2)
        assertTrue(r.values.all { it.blocked == null })
        assertTrue(r.getValue(ListeningMode.NoiseCancelling).current)
    }

    @Test
    fun adaptiveIsGreyedWhereTheModelLacksIt() {
        val r = rows(EarbudModel.AirPodsPro)
        assertNull(r.getValue(ListeningMode.Transparency).blocked)
        assertEquals("not on these earbuds.", r.getValue(ListeningMode.Adaptive).blocked)
    }

    @Test
    fun transparencyIsGreyedWhereTheModelOnlyCancels() {
        val r = rows(EarbudModel.BeatsStudio3)
        assertNull(r.getValue(ListeningMode.Off).blocked)
        assertNull(r.getValue(ListeningMode.NoiseCancelling).blocked)
        assertEquals("not on these earbuds.", r.getValue(ListeningMode.Transparency).blocked)
        assertEquals("not on these earbuds.", r.getValue(ListeningMode.Adaptive).blocked)
    }

    @Test
    fun aModelWithoutNoiseControlGreysEveryRow() {
        val r = rows(EarbudModel.AirPods2)
        assertTrue(r.values.all { it.blocked == "AirPods (2nd gen) have no noise control." })
    }

    @Test
    fun withoutAccessOrConnectionNothingCanBeChosen() {
        assertTrue(rows(EarbudModel.AirPodsPro2, access = EarbudsAccess.NotGranted).values.all { it.blocked == accessLine(EarbudsAccess.NotGranted, sdk) })
        assertTrue(rows(EarbudModel.AirPodsPro2, connected = false).values.all { it.blocked == "connect the earbuds to change this." })
    }

    @Test
    fun aFailedConnectionSaysWhy() {
        val phone = rows(EarbudModel.AirPodsPro2, LinkState.Failed(LinkFailure.PhoneCannot))
        assertTrue(phone.values.all { it.blocked == failureLine(LinkFailure.PhoneCannot) })
        val set = rows(EarbudModel.AirPodsPro2, LinkState.Failed(LinkFailure.NoAnswer))
        assertTrue(set.values.all { it.blocked == failureLine(LinkFailure.NoAnswer) })
    }

    @Test
    fun anOlderAndroidIsNotRuledOutBeforeTheConnectionIsTried() {
        val old = modeRows(EarbudModel.AirPodsPro2, granted, true, LinkState.Opening, 30)
        assertTrue(old.all { it.blocked == "connecting to the earbuds…" })
        assertTrue(modeRows(EarbudModel.AirPodsPro2, granted, true, ready, 30).any { it.blocked == null })
    }

    @Test
    fun thePermissionLineNamesWhatThisVersionAsksFor() {
        assertEquals("needs the nearby devices permission.", accessLine(EarbudsAccess.NotGranted, 31))
        assertEquals("needs the location permission.", accessLine(EarbudsAccess.NotGranted, 30))
    }

    @Test
    fun whileOpeningNothingCanBeChosenYet() {
        assertTrue(rows(EarbudModel.AirPodsPro2, LinkState.Opening).values.all { it.blocked != null && !it.current })
    }

    @Test
    fun unwornSetsAskToBeWorn() {
        val r = rows(EarbudModel.AirPodsPro2, ready.copy(anyInEar = false))
        assertTrue(r.values.all { it.blocked == "put an earbud in to change this." })
        val max = rows(EarbudModel.AirPodsMax, ready.copy(anyInEar = false))
        assertTrue(max.values.all { it.blocked == "put the headphones on to change this." })
        // Not said yet is not taken as unworn.
        assertNull(rows(EarbudModel.AirPodsPro2, ready.copy(anyInEar = null)).getValue(ListeningMode.Transparency).blocked)
    }

    @Test
    fun offIsGreyedWhenTheSetLeavesItOut() {
        val r = rows(EarbudModel.AirPodsPro2, ready.copy(settings = mapOf(BudSetting.AllowOff to 0)))
        assertNotNull(r.getValue(ListeningMode.Off).blocked)
        assertNull(r.getValue(ListeningMode.Transparency).blocked)
    }

    @Test
    fun anUnknownSetIsOfferedThePlainThree() {
        val r = rows(null)
        assertNull(r.getValue(ListeningMode.Off).blocked)
        assertNotNull(r.getValue(ListeningMode.Adaptive).blocked)
    }

    @Test
    fun earPauseNeedsEarDetectionAndAccess() {
        assertNull(earPauseRowBlocked(EarbudModel.AirPodsPro2, granted, sdk))
        assertNull(earPauseRowBlocked(null, granted, sdk))
        assertNotNull(earPauseRowBlocked(EarbudModel.BeatsStudioBuds, granted, sdk))
        assertEquals(accessLine(EarbudsAccess.BluetoothOff, sdk), earPauseRowBlocked(EarbudModel.AirPodsPro2, EarbudsAccess.BluetoothOff, sdk))
    }

    @Test
    fun theHomeLineDimsAMissingPart() {
        val absent = Color.Red
        val line = batteriesLine(partLines(EarbudModel.AirPodsPro2, Broadcast(EarbudModel.AirPodsPro2, Battery(80, false), Battery(70, true))), absent)
        assertEquals("left 80% · right 70% · case", line.text)
        val dimmed = line.spanStyles.single()
        assertEquals(absent, dimmed.item.color)
        assertEquals("case", line.text.substring(dimmed.start, dimmed.end))
    }

    @Test
    fun aHeadsetShowsOneBattery() {
        val parts = partLines(EarbudModel.AirPodsMax, Broadcast(EarbudModel.AirPodsMax, headset = Battery(40, false)))
        assertEquals(listOf(Part.Headset), parts.map { it.part })
        assertEquals("battery 40%", batteriesLine(parts, Color.Red).text)
    }

    @Test
    fun theBroadcastsPartsWinOverARememberedHeadset() {
        val parts = partLines(EarbudModel.AirPodsMax, Broadcast(null, left = Battery(80, false), right = Battery(70, false)))
        assertEquals(listOf(Part.Left, Part.Right, Part.Case), parts.map { it.part })
    }

    @Test
    fun nowPlayingShowsTheLowerBud() {
        assertEquals(60, lowestBud(Broadcast(EarbudModel.AirPodsPro2, Battery(80, false), Battery(60, false))))
        assertEquals(80, lowestBud(Broadcast(EarbudModel.AirPodsPro2, Battery(80, false), null)))
        assertEquals(40, lowestBud(Broadcast(EarbudModel.AirPodsMax, headset = Battery(40, false))))
        assertNull(lowestBud(Broadcast(EarbudModel.AirPodsPro2)))
        assertNull(lowestBud(null))
    }

    @Test
    fun aModeLeftOutOfThePressAndHoldCycleIsGreyed() {
        // Noise cancelling and transparency only; off is allowed, so it stays open though not in the cycle.
        val r = rows(EarbudModel.AirPodsPro2, ready.copy(settings = mapOf(BudSetting.AllowOff to 1, BudSetting.ModeCycle to 0x06)))
        assertEquals("left out of the press-and-hold modes. add it to them below to choose it.", r.getValue(ListeningMode.Adaptive).blocked)
        assertNull(r.getValue(ListeningMode.NoiseCancelling).blocked)
        assertNull(r.getValue(ListeningMode.Transparency).blocked)
        assertNull(r.getValue(ListeningMode.Off).blocked)
        // With nothing sent the default cycle holds every mode but off.
        assertTrue(rows(EarbudModel.AirPodsPro2).values.all { it.blocked == null })
        // A model without the cycle setting is not held to one.
        assertNull(rows(EarbudModel.BeatsFitPro, ready.copy(settings = mapOf(BudSetting.ModeCycle to 0x03))).getValue(ListeningMode.Transparency).blocked)
    }

    @Test
    fun theLinksBatteriesStandOverTheBroadcastsAndAloneWithoutOne() {
        val tens = Broadcast(EarbudModel.AirPodsPro3, left = Battery(90, false), right = Battery(90, false), case = Battery(80, false), leftInEar = true, rightInEar = true)
        val open = LinkState.Open(batteries = AapEvent.Batteries(Battery(87, false), Battery(91, false), null, null))
        val shown = withLinkBatteries(tens, EarbudModel.AirPodsPro3, open)!!
        assertEquals(listOf("left in the ear", "right in the ear"), earLines(shown))
        assertEquals(Battery(87, false), shown.left)
        assertEquals(Battery(91, false), shown.right)
        // A part the set has not reported keeps the broadcast's reading, and so does being worn.
        assertEquals(Battery(80, false), shown.case)
        assertEquals(true, shown.leftInEar)
        // No broadcast heard yet: the set's own report alone, under the model known.
        val alone = withLinkBatteries(null, EarbudModel.AirPodsPro3, open)!!
        assertEquals(EarbudModel.AirPodsPro3, alone.model)
        assertEquals(listOf("87%", "91%", null), partLines(EarbudModel.AirPodsPro3, alone).map { percentText(it.battery) })
        // Closed, or open without a report: the broadcast as it is.
        assertEquals(tens, withLinkBatteries(tens, EarbudModel.AirPodsPro3, LinkState.Closed))
        assertNull(withLinkBatteries(null, EarbudModel.AirPodsPro3, LinkState.Open()))
    }

    @Test
    fun aHeadsetBroadcastNeverHidesTheBudsTheLinkReports() {
        // Without the identity key the broadcast taken can be a neighbour's headset.
        val neighbour = Broadcast(EarbudModel.AirPodsMax, headset = Battery(40, false), worn = true)
        val open = LinkState.Open(batteries = AapEvent.Batteries(Battery(87, false), Battery(91, true), Battery(60, false), null))
        val shown = withLinkBatteries(neighbour, EarbudModel.AirPodsPro3, open)!!
        assertNull(shown.headset)
        assertNull(shown.worn)
        // The page draws its worn lines from the same merged reading, so the neighbour's is not shown.
        assertEquals(emptyList<String>(), earLines(shown))
        assertEquals(EarbudModel.AirPodsPro3, shown.model)
        val lines = partLines(EarbudModel.AirPodsPro3, shown)
        assertEquals(listOf(Part.Left, Part.Right, Part.Case), lines.map { it.part })
        assertEquals(listOf("87%", "91%", "60%"), lines.map { percentText(it.battery) })
        // And the reverse: a headset on the link is not shown a neighbour's buds.
        val buds = Broadcast(EarbudModel.AirPodsPro2, left = Battery(90, false), right = Battery(90, false))
        val headset = LinkState.Open(batteries = AapEvent.Batteries(null, null, null, Battery(55, false)))
        val alone = withLinkBatteries(buds, EarbudModel.AirPodsMax, headset)!!
        assertEquals(listOf(PartLine(Part.Headset, "battery", Battery(55, false))), partLines(EarbudModel.AirPodsMax, alone))
    }

    @Test
    fun aBroadcastOfTheOtherModelKindIsDroppedEvenWithoutABattery() {
        // A neighbour's headset reading no battery but worn: its model alone says it is not the buds.
        val neighbour = Broadcast(EarbudModel.AirPodsMax, worn = true)
        val open = LinkState.Open(batteries = AapEvent.Batteries(Battery(87, false), Battery(91, false), null, null))
        val shown = withLinkBatteries(neighbour, EarbudModel.AirPodsPro3, open)!!
        assertEquals(EarbudModel.AirPodsPro3, shown.model)
        assertEquals(emptyList<String>(), earLines(shown))
        // And the reverse: buds with no battery but in the ear, while the link reports a headset.
        val buds = Broadcast(EarbudModel.AirPodsPro2, leftInEar = true, rightInEar = true)
        val headset = LinkState.Open(batteries = AapEvent.Batteries(null, null, null, Battery(55, false)))
        val alone = withLinkBatteries(buds, EarbudModel.AirPodsMax, headset)!!
        assertEquals(EarbudModel.AirPodsMax, alone.model)
        assertEquals(emptyList<String>(), earLines(alone))
        // A broadcast of the same kind with no battery keeps its worn state.
        val own = Broadcast(EarbudModel.AirPodsPro3, leftInEar = true, rightInEar = false)
        assertEquals(listOf("left in the ear", "right out of the ear"), earLines(withLinkBatteries(own, EarbudModel.AirPodsPro3, open)))
    }

    @Test
    fun aPartTheLinkSaysIsOutOfReachShowsNoReading() {
        // The broadcast still carries the case's last reading, kept while a bud was in it.
        val tens = Broadcast(EarbudModel.AirPodsPro3, left = Battery(90, false), right = Battery(90, false), case = Battery(80, true))
        val caseGone = AapEvent.Batteries(Battery(87, false), Battery(91, false), null, null, away = setOf(AapEvent.Batteries.Part.Case))
        val shown = withLinkBatteries(tens, EarbudModel.AirPodsPro3, LinkState.Open(batteries = caseGone))!!
        assertNull(shown.case)
        assertEquals(listOf("87%", "91%", null), partLines(EarbudModel.AirPodsPro3, shown).map { percentText(it.battery) })
    }

    @Test
    fun theLinksKindHoldsWhenEveryPartItNamesIsOutOfReach() {
        // A headset the link names only to say it is out of reach, heard broadcasting as a model not known.
        val unknown = Broadcast(null, headset = Battery(40, false))
        val headsetAway = AapEvent.Batteries(null, null, null, null, away = setOf(AapEvent.Batteries.Part.Single))
        val shown = withLinkBatteries(unknown, null, LinkState.Open(batteries = headsetAway))!!
        assertNull(shown.headset)
        assertEquals(listOf(PartLine(Part.Headset, "battery", null)), partLines(null, shown))
        // Buds out of reach, with a headset remembered from before and a neighbour's headset heard.
        val budsAway = AapEvent.Batteries(null, null, null, null, away = setOf(AapEvent.Batteries.Part.Left, AapEvent.Batteries.Part.Right))
        val neighbour = Broadcast(null, headset = Battery(60, false))
        val buds = withLinkBatteries(neighbour, EarbudModel.AirPodsMax, LinkState.Open(batteries = budsAway))!!
        assertEquals(listOf(Part.Left, Part.Right, Part.Case), partLines(EarbudModel.AirPodsMax, buds).map { it.part })
        assertTrue(partLines(EarbudModel.AirPodsMax, buds).all { it.battery == null })
        // A report naming no part leaves the kind to the broadcast and the model, as before.
        assertNull(withLinkBatteries(neighbour, EarbudModel.AirPodsMax, LinkState.Open(batteries = AapEvent.Batteries(null, null, null, null)))!!.form)
    }
}
