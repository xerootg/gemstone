package io.github.xerootg.gemstone.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import io.github.xerootg.gemstone.GemApp
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** What the phone says and does, in the pure rules the screens draw with. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = GemApp::class)
class PhoneTest {
    private val zone = ZoneId.of("America/New_York")

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int) =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    private fun now(): ZonedDateTime = ZonedDateTime.of(2026, 12, 22, 16, 50, 0, 0, zone)

    private fun entry(
        number: String = "(207) 555-0123",
        kind: CallKind = CallKind.Incoming,
        at: Long = at(2026, 12, 22, 15, 52),
        label: String? = "Mobile",
        name: String? = "Caroline",
    ) = CallEntry(id = 1, number = number, kind = kind, at = at, seconds = 64, label = label, name = name)

    @Test
    fun aRowNamesItsPersonWhereTheLogKnowsOne() {
        assertEquals("Caroline", PhoneLines.title(entry()))
        // A number alone, written the way this country writes it.
        assertTrue(PhoneLines.title(entry(name = null)).contains("555"))
        // No number at all: the call is still named.
        assertEquals("unknown number", PhoneLines.title(entry(number = "", name = null)))
    }

    @Test
    fun aRowsLineIsWhatItWasTheNumbersKindAndWhen() {
        // Today: the time alone.
        assertEquals("incoming, mobile, 3:52pm", PhoneLines.detail(entry(), now(), false, java.util.Locale.US))
        // On the 24 hour clock, without its leading zero.
        assertEquals("incoming, mobile, 15:52", PhoneLines.detail(entry(), now(), true, java.util.Locale.US))
        // This week: the day with the time.
        assertEquals("outgoing, mobile, Mon 4:52pm", PhoneLines.detail(entry(kind = CallKind.Outgoing, at = at(2026, 12, 21, 16, 52)), now(), false, java.util.Locale.US))
        // Older: the day of the month.
        assertEquals("missed, 12 Dec 9 am", PhoneLines.detail(entry(kind = CallKind.Missed, label = null, at = at(2026, 12, 12, 9, 0)), now(), false, java.util.Locale.US))
    }

    @Test
    fun aMissedCallIsTheOnlyOneDrawnInAccent() {
        assertTrue(PhoneLines.missed(entry(kind = CallKind.Missed)))
        for (kind in listOf(CallKind.Incoming, CallKind.Outgoing, CallKind.Declined, CallKind.Blocked, CallKind.Voicemail)) {
            assertFalse(PhoneLines.missed(entry(kind = kind)))
        }
    }

    @Test
    fun theKeypadMatchesWhoANumberBeginsWith() {
        val directory = listOf(
            DirectoryEntry("Damian", listOf("home" to "2075550100", "mobile" to "2075550123")),
            DirectoryEntry("Caroline", listOf("mobile" to "2075550456")),
        )
        assertEquals("207555", KeypadRules.digits("(207) 555"))
        // The typed digits are the beginning of a number, whatever it is written with.
        assertEquals(Match("Damian", "2075550100", "home"), KeypadRules.match("(20", directory))
        assertEquals(Match("Damian", "2075550100", "home"), KeypadRules.match("207555", directory))
        assertEquals(Match("Caroline", "2075550456", "mobile"), KeypadRules.match("2075550456", directory))
        // Nothing typed, or nobody who begins with it, is no one.
        assertNull(KeypadRules.match("", directory))
        assertNull(KeypadRules.match("999", directory))
    }

    @Test
    fun speedDialHoldsNineAndKeepsItsNumbersOnce() {
        val slot = SpeedSlot("Mom", "home", "2075550100")
        val other = SpeedSlot("Caroline", "mobile", "2075550123")
        assertEquals(listOf(slot), SpeedDialRules.add(emptyList(), slot))
        // The nine are the most, and a number on the dial once stays once.
        val full = List(SpeedDialRules.MOST) { SpeedSlot("n$it", "phone", "207555$it") }
        assertEquals(full, SpeedDialRules.add(full, other))
        val room = full.dropLast(1)
        assertEquals(room + other, SpeedDialRules.add(room, other))
        assertEquals(listOf(slot, other), SpeedDialRules.add(listOf(slot, other), slot.copy(label = "mobile")))
        // Taken off by the number, whatever it was written with.
        assertEquals(emptyList<SpeedSlot>(), SpeedDialRules.remove(listOf(slot), "(207) 555 0100"))
    }

    @Test
    fun theKeysOfACallDoWhatTheirScreensSay() {
        val incoming = OnCall(number = "2075550123", name = "Caroline", incoming = true, held = false, muted = false, speaker = false, keypad = false, since = null)
        // An answer takes it: the clock starts, and the call stands.
        val answered = OnCallRules.press("answer", incoming, 1000L)
        assertEquals(1000L, answered.since)
        assertTrue(OnCallRules.stands("answer", incoming))
        assertFalse(answered.incoming)
        // An answer on a call already on does nothing.
        assertEquals(incoming.copy(incoming = false, since = 5L), OnCallRules.press("answer", incoming.copy(incoming = false, since = 5L), 1000L))
        // A decline and an end put the call down.
        assertFalse(OnCallRules.stands("decline", incoming))
        val on = answered.copy(held = false, muted = false, speaker = false, keypad = false)
        assertEquals(on.copy(held = true), OnCallRules.press("hold", on, 1L))
        assertEquals(on.copy(muted = true), OnCallRules.press("mute", on, 1L))
        assertEquals(on.copy(speaker = true), OnCallRules.press("speaker", on, 1L))
        assertEquals(on.copy(keypad = true), OnCallRules.press("keypad", on, 1L))
        assertFalse(OnCallRules.stands("end", on))
    }

    @Test
    fun aCallsClockCountsFromWhenItWasAnswered() {
        assertEquals(0, InCallRules.seconds(1000L, 1000L))
        assertEquals(64, InCallRules.seconds(1000L, 65_000L))
        assertEquals("1:04", InCallRules.clock(64))
        assertEquals("12:00", InCallRules.clock(12 * 60))
        // Only the ways an incoming call is met do anything on the incoming screen.
        assertTrue(InCallRules.worksOnIncoming("answer"))
        assertTrue(InCallRules.worksOnIncoming("decline"))
        assertTrue(InCallRules.worksOnIncoming("text reply"))
        assertFalse(InCallRules.worksOnIncoming("hold"))
    }

    @Test
    fun theTextsThatAnswerACallAreThree() {
        assertEquals(3, TextReplies.ALL.size)
        assertTrue(TextReplies.ALL.all { it.isNotBlank() })
    }
}
