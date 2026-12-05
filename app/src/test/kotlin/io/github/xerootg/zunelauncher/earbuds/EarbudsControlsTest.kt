package io.github.xerootg.zunelauncher.earbuds

import androidx.compose.ui.graphics.Color
import io.github.xerootg.zunelauncher.earbuds.capod.Battery
import io.github.xerootg.zunelauncher.earbuds.capod.Broadcast
import io.github.xerootg.zunelauncher.earbuds.capod.EarbudModel
import io.github.xerootg.zunelauncher.earbuds.capod.ListeningMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EarbudsControlsTest {
    private val granted = EarbudsAccess.Granted
    private val ready = LinkState.Open(mode = ListeningMode.NoiseCancelling, allowOff = true, anyInEar = true)

    private fun rows(model: EarbudModel?, link: LinkState = ready, connected: Boolean = true, access: EarbudsAccess = granted) =
        modeRows(model, access, connected, link).associateBy { it.mode }

    @Test
    fun allFourRowsStayInOrder() {
        assertEquals(ListeningMode.entries, modeRows(EarbudModel.AirPods2, granted, false, LinkState.Closed).map { it.mode })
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
        assertTrue(rows(EarbudModel.AirPodsPro2, access = EarbudsAccess.NotGranted).values.all { it.blocked == accessLine(EarbudsAccess.NotGranted) })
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
        val r = rows(EarbudModel.AirPodsPro2, ready.copy(allowOff = false))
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
        assertNull(earPauseRowBlocked(EarbudModel.AirPodsPro2, granted))
        assertNull(earPauseRowBlocked(null, granted))
        assertNotNull(earPauseRowBlocked(EarbudModel.BeatsStudioBuds, granted))
        assertEquals(accessLine(EarbudsAccess.BluetoothOff), earPauseRowBlocked(EarbudModel.AirPodsPro2, EarbudsAccess.BluetoothOff))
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
    fun nowPlayingShowsTheLowerBud() {
        assertEquals(60, lowestBud(Broadcast(EarbudModel.AirPodsPro2, Battery(80, false), Battery(60, false))))
        assertEquals(80, lowestBud(Broadcast(EarbudModel.AirPodsPro2, Battery(80, false), null)))
        assertEquals(40, lowestBud(Broadcast(EarbudModel.AirPodsMax, headset = Battery(40, false))))
        assertNull(lowestBud(Broadcast(EarbudModel.AirPodsPro2)))
        assertNull(lowestBud(null))
    }
}
