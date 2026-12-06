/*
 * Derived from CAPod (https://github.com/d4rken-org/capod)
 * Copyright (C) Matthias Urhahn (d4rken) and contributors.
 * Licensed under the GNU General Public License, version 3. See third_party/capod/NOTICE.
 * Rewritten and cut down for this project, 2026.
 */
package io.github.xerootg.zunelauncher.earbuds.capod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Broadcasts from CAPod's test suite (https://github.com/d4rken-org/capod, GPL v3), with the
 * values its tests expect; see third_party/capod/NOTICE. CAPod credits several of them to its
 * users' reports and to OpenPods' issue tracker.
 */
class ProximityTest {
    private fun hex(text: String) = text.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun decode(text: String) = Proximity.decode(hex(text))

    @Test
    fun airPodsPro2AllChargingInTheCase() {
        val b = decode("07 19 01 14 20 55 88 F9 51 00 04 20 50 03 CA D5 C9 AC 0F FA 84 78 94 5A 4D DF F5")!!
        assertEquals(EarbudModel.AirPodsPro2, b.model)
        assertEquals(Battery(80, true), b.left)
        assertEquals(Battery(80, true), b.right)
        assertEquals(Battery(90, true), b.case)
        assertEquals(false, b.leftInEar)
        assertEquals(false, b.rightInEar)
    }

    @Test
    fun airPodsPro2BothInTheEarCaseUnread() {
        val b = decode("07 19 01 14 20 2B 9A 8F 01 00 04 0F 26 1A C4 2B FA 2F B9 B6 08 CD 60 CB DF 75 AB")!!
        assertEquals(Battery(100, false), b.left)
        assertEquals(Battery(90, false), b.right)
        assertNull(b.case)
        assertEquals(true, b.leftInEar)
        assertEquals(true, b.rightInEar)
    }

    @Test
    fun airPods2OneBudInTheEar() {
        val b = decode("07 19 01 0F 20 02 F9 8F 01 00 05 F2 7E 14 E0 54 0A 53 69 5B 7D F2 15 1F D7 B1 12")!!
        assertEquals(EarbudModel.AirPods2, b.model)
        assertNull(b.left)
        assertEquals(90, b.right?.percent)
        assertEquals(false, b.leftInEar)
        assertEquals(true, b.rightInEar)
        assertNull(b.case)
    }

    @Test
    fun airPodsProCaseHalfFull() {
        val b = decode("07 19 01 0E 20 54 AA B5 31 00 00 E0 0C A7 8A 60 4B D3 7D F4 60 4F 2C 73 E9 A7 F4")!!
        assertEquals(EarbudModel.AirPodsPro, b.model)
        assertEquals(Battery(100, true), b.left)
        assertEquals(Battery(100, true), b.right)
        assertEquals(Battery(50, false), b.case)
    }

    @Test
    fun beatsFitProRightBudCharging() {
        val b = decode("07 19 01 12 20 04 FA 92 54 11 24 CE B1 DF 9D 8D F5 E3 37 60 B1 23 8B 90 3B 63 3F")!!
        assertEquals(EarbudModel.BeatsFitPro, b.model)
        assertNull(b.left)
        assertEquals(Battery(100, true), b.right)
        assertEquals(Battery(20, false), b.case)
    }

    @Test
    fun airPodsMaxIsOneHeadset() {
        val b = decode("07 19 01 0A 20 62 04 80 01 0F 40 0D 70 50 16 F2 40 83 16 BF 10 16 34 9B 74 84 E8")!!
        assertEquals(EarbudModel.AirPodsMax, b.model)
        assertEquals(Battery(40, false), b.headset)
        assertNull(b.left)
        assertNull(b.case)
    }

    @Test
    fun airPodsMax2WornInEitherBit() {
        assertEquals(true, decode("07 19 01 2D 20 2B F6 8F 03 14 05 E7 17 3C 7D 65 B8 F3 94 45 12 90 EB E3 24 D3 3E")!!.worn)
        assertEquals(false, decode("07 19 01 2D 20 20 F6 8F 03 14 04 91 DF 89 19 E4 87 FB E9 DA 39 CE 26 BC AD 57 05")!!.worn)
        assertEquals(true, decode("07 19 01 2D 20 29 F6 8F 03 14 04 E1 8B 99 98 20 0B C3 C1 12 2D B0 43 98 94 D6 A0")!!.worn)
    }

    @Test
    fun beatsStudio3IsKnownByItsFirstModelByte() {
        val b = decode("07 19 01 09 20 62 04 80 01 0F 40 0D 70 50 16 F2 40 83 16 BF 10 16 34 9B 74 84 E8")!!
        assertEquals(EarbudModel.BeatsStudio3, b.model)
        assertEquals(40, b.headset?.percent)
        // Beats headphones say nothing of charging or being worn.
        assertNull(b.headset?.charging)
        assertNull(b.worn)
    }

    @Test
    fun anUnknownModelKeepsItsBatteriesAndNothingElse() {
        val b = decode("07 19 01 77 20 2B 9A 8F 01 00 04 0F 26 1A C4 2B FA 2F B9 B6 08 CD 60 CB DF 75 AB")!!
        assertNull(b.model)
        assertEquals(100, b.left?.percent)
        assertEquals(90, b.right?.percent)
        assertNull(b.leftInEar)
    }

    @Test
    fun anotherLengthIsReadAsNotKnown() {
        // The same layout at a length genuine sets do not use, as copies send it.
        val b = decode("07 11 01 14 20 2B 9A 8F 01 00 04 0F 26 1A C4 2B FA 2F B9")!!
        assertNull(b.model)
    }

    @Test
    fun malformedBroadcastsAreIgnored() {
        assertNull(decode(""))
        assertNull(decode("07"))
        // Says 25 bytes follow, carries 3.
        assertNull(decode("07 19 01 14 20"))
        // Too short for the status.
        assertNull(decode("07 03 01 14 20"))
        // The same type with another first byte is not the status.
        assertNull(decode("07 19 07 14 20 55 88 F9 51 00 04 20 50 03 CA D5 C9 AC 0F FA 84 78 94 5A 4D DF F5"))
        // Another message type only.
        assertNull(decode("10 05 01 18 44 55 66"))
    }

    @Test
    fun theStatusIsFoundAfterAnotherMessage() {
        val b = decode("10 02 01 18 07 19 01 14 20 55 88 F9 51 00 04 20 50 03 CA D5 C9 AC 0F FA 84 78 94 5A 4D DF F5")
        assertEquals(EarbudModel.AirPodsPro2, b?.model)
    }

    @Test
    fun everyModelCodeIsDistinct() {
        val codes = EarbudModel.entries.map { it.code }
        assertEquals(codes.size, codes.toSet().size)
    }

    @Test
    fun aModelNumberNamesItsModel() {
        assertEquals(EarbudModel.AirPodsPro2, EarbudModel.forModelNumber(" a2698 "))
        assertEquals(EarbudModel.BeatsFitPro, EarbudModel.forModelNumber("A2577"))
        assertNull(EarbudModel.forModelNumber("A0000"))
    }

    // AirPods Pro 3 broadcasts as CAPod's tests carry them (AirPodsPro3Test).
    @Test
    fun airPodsPro3BothInTheEarCaseUnread() {
        val b = decode("07 19 01 27 20 0B 99 8F 11 00 04 BD A7 3B FF 2D 8A 3C AF 9B 1A 7C 74 B7 A9 D1 C3")!!
        assertEquals(EarbudModel.AirPodsPro3, b.model)
        assertEquals(Battery(90, false), b.left)
        assertEquals(Battery(90, false), b.right)
        assertNull(b.case)
        assertEquals(true, b.leftInEar)
        assertEquals(true, b.rightInEar)
    }

    @Test
    fun airPodsPro3OneBudChargingInTheCase() {
        val b = decode("07 19 01 27 20 53 AA 98 32 00 05 49 0A B8 BF 8E 29 D8 70 12 0D A7 0C CE 77 56 00")!!
        assertEquals(EarbudModel.AirPodsPro3, b.model)
        assertEquals(Battery(100, false), b.left)
        assertEquals(Battery(100, true), b.right)
        assertEquals(Battery(80, false), b.case)
        assertEquals(true, b.leftInEar)
        assertEquals(false, b.rightInEar)
    }
}
