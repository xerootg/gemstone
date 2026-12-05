/*
 * Derived from CAPod (https://github.com/d4rken-org/capod)
 * Copyright (C) Matthias Urhahn (d4rken) and contributors.
 * Licensed under the GNU General Public License, version 3. See third_party/capod/NOTICE.
 * Rewritten and cut down for this project, 2026.
 */
package io.github.xerootg.zunelauncher.earbuds.capod

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Frames as CAPod's tests and captures show them (https://github.com/d4rken-org/capod, GPL v3); see third_party/capod/NOTICE. */
class AapTest {
    private fun hex(text: String) = text.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun setsEachListeningMode() {
        assertArrayEquals(hex("04 00 04 00 09 00 0D 01 00 00 00"), Aap.setMode(ListeningMode.Off))
        assertArrayEquals(hex("04 00 04 00 09 00 0D 02 00 00 00"), Aap.setMode(ListeningMode.NoiseCancelling))
        assertArrayEquals(hex("04 00 04 00 09 00 0D 03 00 00 00"), Aap.setMode(ListeningMode.Transparency))
        assertArrayEquals(hex("04 00 04 00 09 00 0D 04 00 00 00"), Aap.setMode(ListeningMode.Adaptive))
    }

    @Test
    fun theExtendedSetupMessage() {
        assertArrayEquals(hex("04 00 04 00 4D 00 D7 00 00 00 00 00 00 00"), Aap.initExt)
    }

    @Test
    fun readsTheListeningMode() {
        assertEquals(AapEvent.Mode(ListeningMode.NoiseCancelling), Aap.read(hex("04 00 04 00 09 00 0D 02 00 00 00")))
        assertEquals(AapEvent.Mode(ListeningMode.Off), Aap.read(hex("04 00 04 00 09 00 0D 01 00 00 00")))
        assertNull(Aap.read(hex("04 00 04 00 09 00 0D 09 00 00 00")))
    }

    @Test
    fun readsTheAllowOffSetting() {
        assertEquals(AapEvent.AllowOff(true), Aap.read(hex("04 00 04 00 09 00 34 01 00 00 00")))
        assertEquals(AapEvent.AllowOff(false), Aap.read(hex("04 00 04 00 09 00 34 02 00 00 00")))
    }

    @Test
    fun readsTheOpeningAnswer() {
        assertEquals(AapEvent.Opened(true), Aap.read(hex("01 00 04 00 00 00 01 00 03 00 04 00 B1 E1 04 00 51 E2")))
        assertEquals(AapEvent.Opened(false), Aap.read(hex("01 00 04 00 01 00 01 00 03 00 04 00 B1 E1 04 00 51 E2")))
    }

    @Test
    fun readsWhetherABudIsInTheEar() {
        // Each bud: 0 in the ear, 1 out, 2 in the case.
        assertEquals(AapEvent.Ears(false), Aap.read(hex("04 00 04 00 06 00 02 02")))
        assertEquals(AapEvent.Ears(false), Aap.read(hex("04 00 04 00 06 00 01 02")))
        assertEquals(AapEvent.Ears(true), Aap.read(hex("04 00 04 00 06 00 00 02")))
        assertEquals(AapEvent.Ears(true), Aap.read(hex("04 00 04 00 06 00 01 00")))
    }

    @Test
    fun readsOnlyTheModelNumberFromTheInformation() {
        val strings = "AirPods".toByteArray() + 0 + "A2084".toByteArray() + 0 + "Apple".toByteArray() + 0 + "S123".toByteArray() + 0
        val frame = hex("04 00 04 00 1D 00 02 ED 00 04 00") + strings
        assertEquals(AapEvent.ModelNumber("A2084"), Aap.read(frame))
    }

    @Test
    fun aNameShapedLikeAModelNumberIsNotTakenForIt() {
        val strings = "A2031".toByteArray() + 0 + "A2084".toByteArray() + 0 + "Apple".toByteArray() + 0
        val frame = hex("04 00 04 00 1D 00 02 ED 00 04 00") + strings
        assertEquals(AapEvent.ModelNumber("A2084"), Aap.read(frame))
    }

    @Test
    fun aNameInAnyScriptDoesNotMoveTheModelNumber() {
        val strings = "耳机".toByteArray() + 0 + "A2084".toByteArray() + 0 + "Apple Inc.".toByteArray() + 0
        val frame = hex("04 00 04 00 1D 00 02 ED 00 04 00") + strings
        assertEquals(AapEvent.ModelNumber("A2084"), Aap.read(frame))
    }

    @Test
    fun malformedFramesAreIgnored() {
        assertNull(Aap.read(ByteArray(0)))
        assertNull(Aap.read(hex("04 00 04")))
        assertNull(Aap.read(hex("04 00 04 00 09")))
        assertNull(Aap.read(hex("04 00 04 00 09 00 0D")))
        assertNull(Aap.read(hex("04 00 04 00 06 00 00")))
        assertNull(Aap.read(hex("04 00 04 00 1D 00 02 00 00")))
        assertNull(Aap.read(hex("09 00 04 00 09 00 0D 02 00 00 00")))
    }
}
