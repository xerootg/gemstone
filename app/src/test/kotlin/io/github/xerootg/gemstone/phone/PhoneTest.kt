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
    fun aMissedOrDeclinedCallIsDrawnInAccent() {
        assertTrue(PhoneLines.missed(entry(kind = CallKind.Missed)))
        // A call declined before it was answered is one nobody took.
        assertTrue(PhoneLines.missed(entry(kind = CallKind.Declined)))
        for (kind in listOf(CallKind.Incoming, CallKind.Outgoing, CallKind.Blocked, CallKind.Voicemail)) {
            assertFalse(PhoneLines.missed(entry(kind = kind)))
        }
    }

    @Test
    fun theKeypadMatchesTheTypedDigitsAnywhereInANumber() {
        val directory = listOf(
            DirectoryEntry("Damian", listOf("home" to "2075550100", "mobile" to "2075550123")),
            DirectoryEntry("Caroline", listOf("mobile" to "2075550456")),
        )
        assertEquals("207555", KeypadRules.digits("(207) 555"))
        // The typed digits are a number's, whatever it is written with, at its front or its end.
        assertEquals(Match("Damian", "2075550100", "home"), KeypadRules.match("2075550100", directory))
        assertEquals(Match("Damian", "2075550100", "home"), KeypadRules.match("0100", directory))
        assertEquals(Match("Caroline", "2075550456", "mobile"), KeypadRules.match("5550456", directory))
        // Nothing typed, no number carrying it, or only keys that are no one's, is no one.
        assertNull(KeypadRules.match("", directory))
        assertNull(KeypadRules.match("999", directory))
        assertNull(KeypadRules.match("*#*", directory))
    }

    @Test
    fun theKeypadSpellsANamesLettersWithTheKeys() {
        val directory = listOf(DirectoryEntry("Caroline", listOf("mobile" to "2075550456")))
        // CAROLINE, read as keys.
        assertEquals(Match("Caroline", "2075550456", "mobile"), KeypadRules.match("22765463", directory))
        // A name's own figures are matched as themselves: STUDIO 2 ends in the key 2.
        assertEquals(
            Match("Studio 2", "5550110", "work"),
            KeypadRules.match("7883462", listOf(DirectoryEntry("Studio 2", listOf("work" to "5550110")))),
        )
        // A name too short to spell the keys typed is no one.
        assertNull(KeypadRules.match("22765463222", directory))
    }

    @Test
    fun theKeypadPrefersANumberThenTheLeastLeftOverThenTheName() {
        // A number match beats a name match: ZOE's one digit over ABE's spelled name.
        assertEquals(
            Match("Zoe", "2", "mobile"),
            KeypadRules.match(
                "2",
                listOf(
                    DirectoryEntry("Abe", listOf("home" to "9990000")),
                    DirectoryEntry("Zoe", listOf("mobile" to "2")),
                ),
            ),
        )
        // Then the match with the least left over: CARA's whole number, not ADA's front.
        assertEquals(
            Match("Cara", "555", "mobile"),
            KeypadRules.match(
                "555",
                listOf(
                    DirectoryEntry("Ada", listOf("home" to "5551234")),
                    DirectoryEntry("Cara", listOf("mobile" to "555")),
                ),
            ),
        )
        // Then the name, alphabetically: three numbers with as much left over each.
        assertEquals(
            Match("Caroline", "2075550456", "mobile"),
            KeypadRules.match(
                "20",
                listOf(
                    DirectoryEntry("Damian", listOf("home" to "2075550100")),
                    DirectoryEntry("Caroline", listOf("mobile" to "2075550456")),
                ),
            ),
        )
    }

    @Test
    fun theKeypadPutsAMatchAtTheFrontOfANumberOverOneDeepInside() {
        // Both carry the typed digits; the one whose match starts at the number's front wins.
        assertEquals(
            Match("Damian", "2075550100", "home"),
            KeypadRules.match(
                "207",
                listOf(
                    DirectoryEntry("Zack", listOf("mobile" to "5552071111")),
                    DirectoryEntry("Damian", listOf("home" to "2075550100")),
                ),
            ),
        )
    }

    @Test
    fun aNameMatchCallsTheNumberThatSharesTheTypedDigits() {
        // A name match names the person; the number called shares the most of what was typed.
        assertEquals(
            Match("Cara", "2272111", "mobile"),
            KeypadRules.match(
                "2272",
                listOf(
                    DirectoryEntry(
                        "Cara",
                        listOf("home" to "9999", "mobile" to "2272111"),
                    ),
                ),
            ),
        )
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
    fun theSearchKeepsTheContactsANameOrANumberCarries() {
        val directory = listOf(
            DirectoryEntry("Damian", listOf("home" to "2075550100", "mobile" to "2075550123")),
            DirectoryEntry("Caroline", listOf("mobile" to "(207) 555-0456")),
        )
        // Nothing typed, or only spaces, keeps every contact.
        assertEquals(directory, ContactsRules.search(directory, ""))
        assertEquals(directory, ContactsRules.search(directory, "   "))
        // By name, whatever case it is typed in.
        assertEquals(listOf("Caroline"), ContactsRules.search(directory, "CAR").map(DirectoryEntry::name))
        // By number, whatever way it is written.
        assertEquals(listOf("Caroline"), ContactsRules.search(directory, "0456").map(DirectoryEntry::name))
        assertEquals(listOf("Caroline"), ContactsRules.search(directory, "(207) 555-0456").map(DirectoryEntry::name))
        // A query two contacts both carry shows each once, in the order they were read.
        assertEquals(listOf("Damian", "Caroline"), ContactsRules.search(directory, "555").map(DirectoryEntry::name))
        // A contact its name and a number both carry shows once.
        val studio = listOf(DirectoryEntry("Studio 2", listOf("work" to "220")))
        assertEquals(studio, ContactsRules.search(studio, "2"))
        // Letters make it a name: the digits of a query with letters search no number.
        assertEquals(emptyList<DirectoryEntry>(), ContactsRules.search(directory, "car 2"))
        // Nothing carries what was typed: no one.
        assertEquals(emptyList<DirectoryEntry>(), ContactsRules.search(directory, "zzz"))
        assertEquals(emptyList<DirectoryEntry>(), ContactsRules.search(directory, "999"))
    }

    /** A call that writes down every key pressed on it. */
    private class RecordingLink(private val callNumber: String) : CallLink {
        val pressed = ArrayList<String>()

        override val number: String get() = callNumber

        override fun answer() {
            pressed.add("answer")
        }

        override fun decline() {
            pressed.add("decline")
        }

        override fun end() {
            pressed.add("end")
        }

        override fun hold(held: Boolean) {
            pressed.add("hold")
        }

        override fun mute(muted: Boolean) {
            pressed.add("mute")
        }

        override fun speaker(on: Boolean) {
            pressed.add("speaker")
        }

        override fun tone(c: Char) {
            pressed.add(c.toString())
        }
    }

    @Test
    fun theKeysOfACallTurnWhatTheScreenShows() {
        val on = OnCall(number = "2075550123", name = "Caroline", incoming = false, held = false, muted = false, speaker = false, keypad = false, since = 1000L)
        assertEquals(on.copy(held = true), OnCallRules.turn("hold", on))
        assertEquals(on.copy(muted = true), OnCallRules.turn("mute", on))
        assertEquals(on.copy(speaker = true), OnCallRules.turn("speaker", on))
        assertEquals(on.copy(keypad = true), OnCallRules.turn("keypad", on))
        assertEquals(on, OnCallRules.turn("nothing", on))
        // The answer, the decline and the end live in the hub, where the link is at hand.
    }

    @Test
    fun theHubAnswersDeclinesAndEndsThroughTheLinkAndTakesTheCallOffTheScreens() {
        val link = RecordingLink("2075550123")
        InCallHub.begin(link, "Caroline", incoming = true)
        assertEquals("2075550123", InCallHub.call.value?.number)
        InCallHub.press("answer", 1000L)
        assertEquals(listOf("answer"), link.pressed)
        assertEquals(false, InCallHub.call.value?.incoming)
        assertEquals(1000L, InCallHub.call.value?.since)
        // A decline after the answer is not a key the screen offers: the call stays on.
        InCallHub.press("hold", 2000L)
        assertEquals(listOf("answer", "hold"), link.pressed)
        // The end key puts the call down on the link, and the screens are cleared with it.
        InCallHub.press("end")
        assertEquals(listOf("answer", "hold", "end"), link.pressed)
        assertNull(InCallHub.call.value)
    }

    @Test
    fun aDeclineOnAnIncomingCallSendsItAwayWithoutAWord() {
        val link = RecordingLink("2075550100")
        InCallHub.begin(link, "Mom", incoming = true)
        InCallHub.press("decline")
        assertEquals(listOf("decline"), link.pressed)
        assertNull(InCallHub.call.value)
    }

    @Test
    fun aSecondCallReplacesTheFirstOnTheScreensAndOnlyItsOwnEndingClearsThem() {
        val first = RecordingLink("2075550100")
        val second = RecordingLink("2075550123")
        InCallHub.begin(first, "Mom", incoming = false)
        InCallHub.begin(second, "Caroline", incoming = true)
        // The screens hold the second call alone.
        assertEquals("2075550123", InCallHub.call.value?.number)
        // The first going (the caller gave up) leaves the second untouched, with its keys live.
        InCallHub.gone(first)
        assertEquals("2075550123", InCallHub.call.value?.number)
        InCallHub.press("hold")
        assertEquals(listOf("hold"), second.pressed)
        // The second ending takes the screens off.
        InCallHub.gone(second)
        assertNull(InCallHub.call.value)
    }

    @Test
    fun aCallsClockCountsFromWhenItWasAnswered() {
        assertEquals(0, InCallRules.seconds(1000L, 1000L))
        assertEquals(64, InCallRules.seconds(1000L, 65_000L))
        assertEquals("1:04", InCallRules.clock(64))
        assertEquals("12:00", InCallRules.clock(12 * 60))
    }

    @Test
    fun theTextsThatAnswerACallAreThree() {
        assertEquals(3, TextReplies.ALL.size)
        assertTrue(TextReplies.ALL.all { it.isNotBlank() })
    }
}
