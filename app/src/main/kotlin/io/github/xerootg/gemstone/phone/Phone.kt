package io.github.xerootg.gemstone.phone

import android.telephony.PhoneNumberUtils
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One call in the phone's history, as Android's call log holds it. The [name] and [label] are the
 * ones the log cached when the call was made, so a row names its person without a contacts read;
 * [seconds] is how long it lasted, none for one that never connected.
 */
data class CallEntry(
    val id: Long,
    val number: String,
    val kind: CallKind,
    val at: Long,
    val seconds: Int,
    val label: String?,
    val name: String?,
)

/** What a call in the log was: who called whom, and how it went. */
enum class CallKind { Incoming, Outgoing, Missed, Voicemail, Declined, Blocked, AnsweredElsewhere, Call }

/** The words a call's line begins with, and whether it is one nobody answered. */
object CallKinds {
    fun word(kind: CallKind): String = when (kind) {
        CallKind.Incoming -> "incoming"
        CallKind.Outgoing -> "outgoing"
        CallKind.Missed -> "missed"
        CallKind.Voicemail -> "voicemail"
        CallKind.Declined -> "declined"
        CallKind.Blocked -> "blocked"
        CallKind.AnsweredElsewhere -> "answered elsewhere"
        CallKind.Call -> "call"
    }

    /**
     * Whether the call is a missed one: drawn in the accent, as Windows Phone drew its own — and
     * a call declined before it was answered is one nobody wanted to take.
     */
    fun missed(kind: CallKind): Boolean = kind == CallKind.Missed || kind == CallKind.Declined
}

/** What the history's rows say. */
object PhoneLines {
    /**
     * A row's title: the person's name where the log knows one, else their number the way this
     * country writes it, else a word for the call that gave no number.
     */
    fun title(entry: CallEntry): String {
        entry.name?.takeIf { it.isNotBlank() }?.let { return it }
        if (entry.number.isNotBlank()) {
            PhoneNumberUtils.formatNumber(entry.number, Locale.getDefault().country)?.let { return it }
            return entry.number
        }
        return "unknown number"
    }

    /**
     * A row's line under the title: what the call was, then the number's kind ("mobile" and
     * such) where the log knows it, then when. Today is the time alone, this week the day and
     * the time, and older the day of the month.
     */
    fun detail(entry: CallEntry, now: ZonedDateTime, is24: Boolean, locale: Locale): String {
        val at = java.time.Instant.ofEpochMilli(entry.at).atZone(now.zone)
        val time = if (is24) {
            DateTimeFormatter.ofPattern("HH:mm", locale).format(at)
        } else {
            DateTimeFormatter.ofPattern(if (at.minute == 0) "h a" else "h:mma", locale).format(at).lowercase(locale)
        }
        val day = when {
            at.toLocalDate() == now.toLocalDate() -> ""
            at.year == now.year && at.toLocalDate().isAfter(now.toLocalDate().minusDays(7)) ->
                DateTimeFormatter.ofPattern("EEE", locale).format(at) + " "
            else -> DateTimeFormatter.ofPattern("d MMM", locale).format(at) + " "
        }
        return listOfNotNull(
            CallKinds.word(entry.kind),
            entry.label?.takeIf { it.isNotBlank() && entry.kind != CallKind.Missed }?.lowercase(locale),
            day + time,
        ).joinToString(", ")
    }

    /** Whether the row is one nobody answered, drawn in the accent. */
    fun missed(entry: CallEntry): Boolean = CallKinds.missed(entry.kind)
}

/** What the keypad matches what is typed against: the launcher's contacts, with their numbers. */
data class DirectoryEntry(val name: String, val numbers: List<Pair<String, String>>)

/** Who a number as typed belongs to: the match the keypad names under the number. */
data class Match(val name: String, val number: String, val label: String)

object KeypadRules {
    /** Only the digits of a number mean anything to a match: spaces, dashes and + are writing. */
    fun digits(number: String): String = number.filter(Char::isDigit)

    /** The letters a key stands for, as the dial reads them; 1 and 0 stand for none. */
    private fun lettersOf(key: Char): String? = when (key) {
        '2' -> "abc"
        '3' -> "def"
        '4' -> "ghi"
        '5' -> "jkl"
        '6' -> "mno"
        '7' -> "pqrs"
        '8' -> "tuv"
        '9' -> "wxyz"
        else -> null
    }

    /** Whether name character [c] is what typed key [key] means: one of its letters, or the digit itself. */
    private fun keyHits(key: Char, c: Char): Boolean {
        val low = c.lowercaseChar()
        return low == key || lettersOf(key)?.contains(low) == true
    }

    /**
     * Who [typed] belongs to: the contact whose number carries the typed digits, or whose name
     * spells them out key by key (2 ABC, 3 DEF, ... 9 WXYZ; * and # have no part). A key meets
     * either its digit or its letters, so a name with a figure in it is spelled the same way.
     * The best match is a number match over a name match, then the one whose match sits nearest
     * the number's front (dialing prefixes beat runs found deep in a number), then the least left
     * over after what matched, then the name, alphabetically. Nothing typed, or no one who
     * matches, is no one.
     */
    fun match(typed: String, directory: List<DirectoryEntry>): Match? {
        val want = digits(typed)
        if (want.isEmpty()) return null
        var best: Match? = null
        var bestRank = Rank(Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE, "", "")
        for (entry in directory) {
            // The numbers come as a label and the number, as the launcher's contacts hold them.
            for ((label, number) in entry.numbers) {
                // A number match: the typed digits sitting in the number's, nearest its front.
                val at = digits(number).indexOf(want)
                if (at >= 0) {
                    val rank = Rank(0, at, digits(number).length - at - want.length, entry.name, number)
                    if (rank < bestRank) {
                        best = Match(entry.name, number, label.ifBlank { "phone" })
                        bestRank = rank
                    }
                }
            }
            // A name match names the whole person; the number called is the one that shares the
            // most of the typed digits, a labelled one over a bare one, then the first.
            val (label, number) = entry.numbers
                .filter { it.first.isNotBlank() }
                .maxByOrNull { digits(it.second).zip(want).count { (a, b) -> a == b } }
                ?: entry.numbers.firstOrNull() ?: continue
            // A name match: the typed keys spelling the name from its front, letter by letter.
            val spelled = entry.name.filter { it.isLetterOrDigit() }.lowercase()
            if (spelled.length >= want.length && want.indices.all { keyHits(want[it], spelled[it]) }) {
                val rank = Rank(1, 0, spelled.length - want.length, entry.name, number)
                if (rank < bestRank) {
                    best = Match(entry.name, number, label.ifBlank { "phone" })
                    bestRank = rank
                }
            }
        }
        return best
    }

    /**
     * The order matches compete in: a number over a name, the match nearest the number's front,
     * the least left over, the name, the number.
     */
    private data class Rank(val kind: Int, val at: Int, val left: Int, val name: String, val number: String) : Comparable<Rank> {
        override fun compareTo(other: Rank): Int =
            compareValuesBy(this, other, { it.kind }, { it.at }, { it.left }, { it.name.lowercase() }, { it.number })
    }
}

/** What the contacts' search keeps: the contacts whose name or a number carries what was typed. */
object ContactsRules {
    /**
     * The contacts of [contacts] [query] keeps: a name carrying it, case-insensitively, or a
     * number whose digits carry the typed digits, so the way a number is written has no part in
     * it. A query with a letter in it is a name and only the names are searched, so the digits
     * of "car 2" cannot find a number. A contact both keep shows once, where it was read.
     * Nothing typed keeps every contact.
     */
    fun search(contacts: List<DirectoryEntry>, query: String): List<DirectoryEntry> {
        val typed = query.trim()
        if (typed.isEmpty()) return contacts
        val wanted = if (typed.any(Char::isLetter)) "" else KeypadRules.digits(typed)
        val low = typed.lowercase()
        return contacts.filter { entry ->
            low in entry.name.lowercase() ||
                wanted.isNotEmpty() && entry.numbers.any { KeypadRules.digits(it.second).contains(wanted) }
        }
    }
}

/** One of the nine the owner can reach with a tap. */
data class SpeedSlot(val name: String, val label: String, val number: String)

object SpeedDialRules {
    const val MOST = 9

    /** [slots] with [slot] added at the end, unless the nine are taken or the number is on one. */
    fun add(slots: List<SpeedSlot>, slot: SpeedSlot): List<SpeedSlot> {
        if (slots.size >= MOST) return slots
        if (slots.any { KeypadRules.digits(it.number) == KeypadRules.digits(slot.number) }) return slots
        return slots + slot
    }

    /** [slots] without the one of [number]. */
    fun remove(slots: List<SpeedSlot>, number: String): List<SpeedSlot> =
        slots.filterNot { KeypadRules.digits(it.number) == KeypadRules.digits(number) }
}

/** The replies an incoming call can be answered with, in the order they are offered. */
object TextReplies {
    val ALL = listOf("Can I call you back?", "On my way", "Be there in five")
}

/** What each key of the in-call screen does, on the state the screen shows. */
object InCallRules {
    /** Whether the key named [what] does anything on [incoming] calls: an answer and a decline do, and nothing else yet. */
    fun worksOnIncoming(what: String): Boolean = what == "answer" || what == "decline" || what == "text reply"

    /** How long a call that began [since] has run, in seconds, read now. */
    fun seconds(since: Long, now: Long): Int = ((now - since) / 1000L).coerceAtLeast(0L).toInt()

    /** The clock the call shows: its minutes and seconds, as the timer does. */
    fun clock(seconds: Int): String = "%d:%02d".format(Locale.ROOT, seconds / 60, seconds % 60)
}
