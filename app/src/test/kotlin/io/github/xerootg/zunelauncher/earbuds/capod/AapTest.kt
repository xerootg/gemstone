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
import org.junit.Assert.assertTrue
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
    fun readsTheSetEndingTheSession() {
        assertEquals(AapEvent.Closed, Aap.read(hex("02 00 04 00 00 00")))
    }

    @Test
    fun readsTheAllowOffSetting() {
        assertEquals(AapEvent.Setting(BudSetting.AllowOff, 1), Aap.read(hex("04 00 04 00 09 00 34 01 00 00 00")))
        assertEquals(AapEvent.Setting(BudSetting.AllowOff, 0), Aap.read(hex("04 00 04 00 09 00 34 02 00 00 00")))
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

    @Test
    fun theOpeningGoesInOrderAndEndsWithTheKeyRequest() {
        assertEquals(
            listOf(
                "00 00 04 00 01 00 02 00 00 00 00 00 00 00 00 00",
                "04 00 04 00 0F 00 FF FF EF FF",
                "04 00 04 00 0F 00 FF FF FF FF",
                "04 00 04 00 4D 00 D7 00 00 00 00 00 00 00",
                "04 00 04 00 30 00 05 00",
            ).map(::hex).map { it.toList() },
            Aap.opening.map { it.toList() },
        )
    }

    @Test
    fun readsBothKeys() {
        val identity = ByteArray(16) { 0x11 }
        val encryption = ByteArray(16) { 0x22 }
        val frame = hex("04 00 04 00 31 00 02 01 00 10 00") + identity + hex("04 00 10 00") + encryption
        val keys = Aap.read(frame) as AapEvent.Keys
        assertArrayEquals(identity, keys.identity)
        assertArrayEquals(encryption, keys.encryption)
    }

    @Test
    fun readsTheIdentityKeyAlone() {
        val identity = ByteArray(16) { 0xAA.toByte() }
        val keys = Aap.read(hex("04 00 04 00 31 00 01 01 00 10 00") + identity) as AapEvent.Keys
        assertArrayEquals(identity, keys.identity)
        assertNull(keys.encryption)
    }

    @Test
    fun keysOfAnotherTypeOrLengthAreNotTaken() {
        // Still read as a reply, so it can be told apart from none, but with no key taken.
        for (frame in listOf(
            hex("04 00 04 00 31 00 01 07 00 10 00") + ByteArray(16),
            hex("04 00 04 00 31 00 01 01 00 08 00") + ByteArray(8),
            // Cut short inside the key.
            hex("04 00 04 00 31 00 01 01 00 10 00") + ByteArray(8),
        )) {
            val keys = Aap.read(frame) as AapEvent.Keys
            assertNull(keys.identity)
            assertNull(keys.encryption)
        }
        assertNull(Aap.read(hex("04 00 04 00 31 00")))
    }

    @Test
    fun theKeysAreNeverPrinted() {
        assertEquals("Keys", AapEvent.Keys(ByteArray(16) { 0x11 }, null).toString())
    }

    @Test
    fun eachSettingIsSentAsCapodSendsIt() {
        // The frames CAPod's own encoder builds for each command, and the value bytes its tests expect.
        val expected = listOf(
            Triple(BudSetting.AllowOff, 1, "04 00 04 00 09 00 34 01 00 00 00"),
            Triple(BudSetting.AllowOff, 0, "04 00 04 00 09 00 34 02 00 00 00"),
            Triple(BudSetting.ModeCycle, 0x0E, "04 00 04 00 09 00 1A 0E 00 00 00"),
            Triple(BudSetting.ModeCycle, 0x1F, "04 00 04 00 09 00 1A 0F 00 00 00"),
            Triple(BudSetting.OneBudNoiseCancelling, 1, "04 00 04 00 09 00 1B 01 00 00 00"),
            Triple(BudSetting.OneBudNoiseCancelling, 0, "04 00 04 00 09 00 1B 02 00 00 00"),
            // Sent the other way round: 100 keeps out the most and goes as 0.
            Triple(BudSetting.AdaptiveStrength, 50, "04 00 04 00 09 00 2E 32 00 00 00"),
            Triple(BudSetting.AdaptiveStrength, -5, "04 00 04 00 09 00 2E 64 00 00 00"),
            Triple(BudSetting.AdaptiveStrength, 150, "04 00 04 00 09 00 2E 00 00 00 00"),
            Triple(BudSetting.ConversationAwareness, 1, "04 00 04 00 09 00 28 01 00 00 00"),
            Triple(BudSetting.ConversationAwareness, 0, "04 00 04 00 09 00 28 02 00 00 00"),
            Triple(BudSetting.PersonalizedVolume, 1, "04 00 04 00 09 00 26 01 00 00 00"),
            Triple(BudSetting.ToneVolume, 50, "04 00 04 00 09 00 1F 32 00 00 00"),
            Triple(BudSetting.ToneVolume, 0, "04 00 04 00 09 00 1F 0F 00 00 00"),
            Triple(BudSetting.ToneVolume, 200, "04 00 04 00 09 00 1F 64 00 00 00"),
            Triple(BudSetting.Microphone, 0, "04 00 04 00 09 00 01 00 00 00 00"),
            Triple(BudSetting.Microphone, 1, "04 00 04 00 09 00 01 01 00 00 00"),
            Triple(BudSetting.Microphone, 2, "04 00 04 00 09 00 01 02 00 00 00"),
            Triple(BudSetting.PressSpeed, 0, "04 00 04 00 09 00 17 00 00 00 00"),
            Triple(BudSetting.PressSpeed, 1, "04 00 04 00 09 00 17 01 00 00 00"),
            Triple(BudSetting.PressSpeed, 2, "04 00 04 00 09 00 17 02 00 00 00"),
            Triple(BudSetting.PressHold, 1, "04 00 04 00 09 00 18 01 00 00 00"),
            Triple(BudSetting.VolumeSwipe, 1, "04 00 04 00 09 00 25 01 00 00 00"),
            Triple(BudSetting.VolumeSwipeLength, 2, "04 00 04 00 09 00 23 02 00 00 00"),
            Triple(BudSetting.CallControls, 0, "04 00 04 00 09 00 24 20 03 00 00"),
            Triple(BudSetting.CallControls, 1, "04 00 04 00 09 00 24 20 02 00 00"),
            Triple(BudSetting.SleepDetection, 1, "04 00 04 00 09 00 35 01 00 00 00"),
            Triple(BudSetting.ChargeLimit, 0, "04 00 04 00 09 00 3B 02 00 00 00"),
        )
        for ((setting, value, frame) in expected) assertArrayEquals("$setting $value", hex(frame), Aap.set(setting, value))
    }

    @Test
    fun eachSettingReadsBackWhatIsSent() {
        val samples = mapOf(
            BudSetting.AllowOff to listOf(0, 1),
            BudSetting.ModeCycle to listOf(0x06, 0x0E),
            BudSetting.AdaptiveStrength to listOf(0, 37, 100),
            BudSetting.ToneVolume to listOf(15, 64, 100),
            BudSetting.Microphone to listOf(0, 1, 2),
            BudSetting.CallControls to listOf(0, 1),
            BudSetting.ChargeLimit to listOf(0, 1),
        )
        for (setting in BudSetting.entries) {
            for (value in samples[setting] ?: listOf(0, 1)) {
                assertEquals("$setting $value", AapEvent.Setting(setting, value), Aap.read(Aap.set(setting, value)))
            }
        }
    }

    @Test
    fun readsTheCallControlsInEveryFormSetsAnswerIn() {
        assertEquals(AapEvent.Setting(BudSetting.CallControls, 0), Aap.read(hex("04 00 04 00 09 00 24 00 03 00 00")))
        assertEquals(AapEvent.Setting(BudSetting.CallControls, 1), Aap.read(hex("04 00 04 00 09 00 24 20 02 00 00")))
        assertEquals(AapEvent.Setting(BudSetting.CallControls, 0), Aap.read(hex("04 00 04 00 09 00 24 21 23 02")))
        assertEquals(AapEvent.Setting(BudSetting.CallControls, 1), Aap.read(hex("04 00 04 00 09 00 24 21 22 03")))
        assertNull(Aap.read(hex("04 00 04 00 09 00 24 20 07 00 00")))
    }

    @Test
    fun valuesNotUnderstoodAreIgnored() {
        assertNull(Aap.read(hex("04 00 04 00 09 00 28 05 00 00 00")))
        assertNull(Aap.read(hex("04 00 04 00 09 00 17 03 00 00 00")))
        // A setting not used here.
        assertNull(Aap.read(hex("04 00 04 00 09 00 2C 01 00 00 00")))
    }

    // Answers captured from real sets in CAPod's own session tests (AirPodsPro3AapSessionTest,
    // AirPodsPro2UsbcAapSessionTest, AirPodsProAapSessionTest; https://github.com/d4rken-org/capod, GPL v3).

    @Test
    fun readsTheOpeningAnswerAsCapodCapturedIt() {
        assertEquals(AapEvent.Opened(true), Aap.read(hex("01 00 04 00 00 00 01 00 03 00 00 00 00 00 00 00 00 00")))
    }

    @Test
    fun readsTheKeyAnswersAsCapodCapturedThem() {
        val captured = listOf(
            // AirPods Pro 3
            Triple(
                "04 00 04 00 31 00 02 01 00 10 00 7C 64 9F C2 6C C1 07 2F 07 A2 BD 34 3A FA 8B A1 04 00 10 00 A3 52 94 92 78 52 5F F0 95 E3 A6 C7 10 32 29 8B",
                0x7C,
                0xA3,
            ),
            // AirPods Pro 2 (USB-C)
            Triple(
                "04 00 04 00 31 00 02 01 00 10 00 A0 94 D4 BB 03 29 03 27 99 39 14 8D C4 64 60 95 04 00 10 00 80 45 5C F4 F7 74 39 B8 4F AF 74 C8 4E 02 17 B7",
                0xA0,
                0x80,
            ),
            // AirPods Pro
            Triple(
                "04 00 04 00 31 00 02 01 00 10 00 9E 46 77 B1 80 CD D7 B4 FA 9E 06 72 21 EB B3 D4 04 00 10 00 2B 95 99 40 E5 7C 6B 7E D8 97 98 0F 1B F7 BF 11",
                0x9E,
                0x2B,
            ),
        )
        for ((frame, identityFirst, encryptionFirst) in captured) {
            val bytes = hex(frame)
            assertEquals(47, bytes.size)
            val keys = Aap.read(bytes) as AapEvent.Keys
            assertEquals(16, keys.identity!!.size)
            assertEquals(identityFirst.toByte(), keys.identity!![0])
            assertEquals(16, keys.encryption!!.size)
            assertEquals(encryptionFirst.toByte(), keys.encryption!![0])
            assertArrayEquals(bytes.copyOfRange(11, 27), keys.identity)
            assertArrayEquals(bytes.copyOfRange(31, 47), keys.encryption)
        }
    }

    // Battery reports as CAPod captured them from AirPods Pro 3 (AirPodsPro3AapSessionTest).
    @Test
    fun readsTheBatteriesToThePercent() {
        val inCase = Aap.read(hex("04 00 04 00 04 00 03 04 01 50 05 01 02 01 4F 05 01 08 01 30 01 01")) as AapEvent.Batteries
        assertEquals(Battery(80, true), inCase.left)
        assertEquals(Battery(79, true), inCase.right)
        assertEquals(Battery(48, true), inCase.case)
        assertNull(inCase.single)
    }

    @Test
    fun aCaseOutOfReachIsNoReading() {
        val worn = Aap.read(hex("04 00 04 00 04 00 03 02 01 4D 02 01 04 01 50 02 01 08 01 00 04 01")) as AapEvent.Batteries
        assertEquals(Battery(77, false), worn.right)
        assertEquals(Battery(80, false), worn.left)
        assertNull(worn.case)
        assertEquals(setOf(AapEvent.Batteries.Part.Case), worn.away)
        // A report naming only a part out of reach still says something.
        val caseGone = Aap.read(hex("04 00 04 00 04 00 01 08 01 00 04 01")) as AapEvent.Batteries
        assertEquals(setOf(AapEvent.Batteries.Part.Case), caseGone.away)
    }

    @Test
    fun aPartOutOfReachDropsItsLastReadingUntilItIsReadAgain() {
        val inCase = AapEvent.Batteries(Battery(80, true), Battery(79, true), Battery(48, true), null)
        val caseGone = AapEvent.Batteries(Battery(78, false), null, null, null, away = setOf(AapEvent.Batteries.Part.Case))
        val worn = caseGone.over(inCase)
        assertEquals(Battery(78, false), worn.left)
        assertEquals(Battery(79, true), worn.right)
        // Neither its last percent nor its charging is kept.
        assertNull(worn.case)
        // A later report that leaves the case out keeps it away; one that reads it brings it back.
        val later = AapEvent.Batteries(null, Battery(77, false), null, null).over(worn)
        assertNull(later.case)
        assertEquals(setOf(AapEvent.Batteries.Part.Case), later.away)
        val back = AapEvent.Batteries(null, null, Battery(47, true), null).over(later)
        assertEquals(Battery(47, true), back.case)
        assertTrue(back.away.isEmpty())
    }

    @Test
    fun aBatteryAbove100IsNoReadingAndNoneAtAllIsNothing() {
        assertNull(Aap.read(hex("04 00 04 00 04 00 01 08 01 7F 02 01")))
        assertNull(Aap.read(hex("04 00 04 00 04 00 00")))
        // Cut short inside the second part: the first still stands.
        val cut = Aap.read(hex("04 00 04 00 04 00 02 04 01 32 02 01 02 01")) as AapEvent.Batteries
        assertEquals(Battery(50, false), cut.left)
        assertNull(cut.right)
    }

    @Test
    fun aLaterReportKeepsThePartsItLeavesOut() {
        val first = AapEvent.Batteries(Battery(80, false), Battery(79, false), Battery(48, true), null)
        val next = AapEvent.Batteries(Battery(78, false), null, null, null)
        assertEquals(AapEvent.Batteries(Battery(78, false), Battery(79, false), Battery(48, true), null), next.over(first))
        assertEquals(next, next.over(null))
    }
}
