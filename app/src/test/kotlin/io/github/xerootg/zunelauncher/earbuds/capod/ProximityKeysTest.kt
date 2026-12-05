/*
 * Derived from CAPod (https://github.com/d4rken-org/capod)
 * Copyright (C) Matthias Urhahn (d4rken) and contributors.
 * Licensed under the GNU General Public License, version 3. See third_party/capod/NOTICE.
 * Rewritten and cut down for this project, 2026.
 */
package io.github.xerootg.zunelauncher.earbuds.capod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The address, keys and broadcast from CAPod's own tests of an AirPods Pro
 * (https://github.com/d4rken-org/capod, GPL v3), checked against the values those tests expect.
 */
class ProximityKeysTest {
    private fun hex(text: String) = text.replace(" ", "").replace("-", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private val identity = hex("79-04-65-1E-E2-CC-D9-26-F2-6E-20-EE-3E-CC-DE-79")
    private val encryption = hex("3B-9C-80-57-E6-45-7F-F2-1B-8E-07-63-6C-99-E0-29")
    private val address = "5A:16:2B:91:D1:CD"

    // The Apple part of the advertisement: the status message's type and length, then its 25 bytes.
    private val broadcast = hex("07 19 01 0E 20 51 9A 98 33 00 04 0C 14 E0 EB 43 3F 4B 22 C0 A9 ED CB 33 E7 09 71")

    @Test
    fun theSetsAddressResolvesWithItsKey() {
        assertTrue(ProximityKeys.resolves(address, identity))
        assertFalse(ProximityKeys.resolves(address, hex("79-04-65-1E-E2-CC-D9-26-F2-6E-20-EE-3E-CC-DE-AA")))
    }

    @Test
    fun anAddressHandedOverBackwardsStillResolves() {
        assertTrue(ProximityKeys.resolves("CD:D1:91:2B:16:5A", identity))
        // Backwards it has the right shape but not the right hash.
        assertFalse(ProximityKeys.resolves("CD:D1:91:2B:16:5B", identity))
        // Backwards it would resolve, but does not have the shape of such an address.
        assertFalse(ProximityKeys.resolves("DC:33:85:2B:16:1A", identity))
    }

    @Test
    fun badInputNeverResolves() {
        assertFalse(ProximityKeys.resolves(address, ByteArray(0)))
        assertFalse(ProximityKeys.resolves("", identity))
        assertFalse(ProximityKeys.resolves("00:$address", identity))
        assertFalse(ProximityKeys.resolves("15A:16:2B:91:D1:CD", identity))
        assertFalse(ProximityKeys.resolves("5A:16:2B:91:D1", identity))
    }

    @Test
    fun withoutTheKeyBatteriesStepInTens() {
        val b = Proximity.decode(broadcast)!!
        assertEquals(Battery(90, false), b.left)
        assertEquals(Battery(100, true), b.right)
        assertEquals(Battery(80, false), b.case)
    }

    @Test
    fun withTheKeyBatteriesAreToThePercent() {
        val b = Proximity.decode(broadcast, encryption)!!
        assertEquals(EarbudModel.AirPodsPro, b.model)
        assertEquals(Battery(98, false), b.left)
        assertEquals(Battery(100, true), b.right)
        assertEquals(Battery(86, false), b.case)
        // The ear bits still come from the plain part.
        assertEquals(Proximity.decode(broadcast)!!.leftInEar, b.leftInEar)
    }

    @Test
    fun thePrivatePartOpensToWhatCapodReads() {
        val message = broadcast.copyOfRange(2, broadcast.size)
        val opened = ProximityKeys.open(message, encryption)!!
        assertEquals("44 E4 62 56 17 FA 06 31 E4 0A 01 13 31 13 4C 40", opened.joinToString(" ") { "%02X".format(it) })
    }

    @Test
    fun aWrongKeyFallsBackToThePlainPart() {
        // Another key opens the bytes to noise: any reading above a hundred is passed over for the
        // plain one, and nothing is thrown.
        val b = Proximity.decode(broadcast, ByteArray(16) { 0x5A })!!
        listOfNotNull(b.left, b.right, b.case).forEach { assertTrue(it.percent in 0..100) }
        assertNull(ProximityKeys.open(ByteArray(10), encryption))
        assertNull(ProximityKeys.open(broadcast.copyOfRange(2, broadcast.size), ByteArray(5)))
    }
}
