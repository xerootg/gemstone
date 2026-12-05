package io.github.xerootg.zunelauncher.sources.feeds

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeParseException

/**
 * Reading the dates and lengths feeds give, which are written every way people have found.
 * Anything that cannot be read is zero, "not known", rather than a failure: a feed with one odd
 * date is still a feed.
 */
internal object FeedDates {
    /**
     * A date in milliseconds since 1970: the mail style RSS asks for ("Wed, 2 Oct 2002 13:00:00
     * GMT", with or without the day's name, the seconds, a four-digit year, or a known zone name)
     * or the ISO style Atom asks for ("2002-10-02T13:00:00Z", with or without an offset or a time).
     */
    fun dateMs(text: String?): Long {
        val value = text?.trim().orEmpty()
        if (value.isEmpty()) return 0
        return mailStyle(value) ?: isoStyle(value) ?: 0
    }

    /** A length in milliseconds: "1:02:03", "62:03", "3723" or "3723.5" seconds. */
    fun durationMs(text: String?): Long {
        val parts = text?.trim()?.takeIf { it.isNotEmpty() }?.split(':') ?: return 0
        if (parts.size > 3) return 0
        var seconds = 0.0
        for (part in parts) {
            val number = part.trim().toDoubleOrNull()?.takeIf { it >= 0 && it.isFinite() } ?: return 0
            seconds = seconds * 60 + number
        }
        return (seconds * 1000).toLong()
    }

    private val MAIL = Regex(
        """^(?:[A-Za-z]+,?\s*)?(\d{1,2})\s+([A-Za-z]{3})[A-Za-z]*\.?\s+(\d{2,4})(?:\s+(\d{1,2}):(\d{2})(?::(\d{2}))?)?\s*(.*)$""",
    )

    private val NUMERIC_ZONE = Regex("""^([+-])(\d{2}):?(\d{2})$""")

    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    // The zone names the mail style allows, and the ones feeds use anyway; hours from UTC.
    private val ZONES = mapOf(
        "gmt" to 0, "ut" to 0, "utc" to 0, "z" to 0,
        "est" to -5, "edt" to -4, "cst" to -6, "cdt" to -5, "mst" to -7, "mdt" to -6, "pst" to -8, "pdt" to -7,
        "bst" to 1, "cet" to 1, "cest" to 2,
    )

    private fun mailStyle(text: String): Long? {
        val match = MAIL.matchEntire(text) ?: return null
        val (day, monthName, yearText, hour, minute, second, zone) = match.destructured
        val month = MONTHS.indexOf(monthName.lowercase()) + 1
        if (month == 0) return null
        val year = yearText.toInt().let { if (yearText.length == 2) (if (it < 50) 2000 + it else 1900 + it) else it }
        return try {
            val local = LocalDateTime.of(year, month, day.toInt(), hour.toIntOrNull() ?: 0, minute.toIntOrNull() ?: 0, second.toIntOrNull() ?: 0)
            local.toInstant(offsetOf(zone)).toEpochMilli()
        } catch (e: java.time.DateTimeException) {
            null
        }
    }

    // "+0100", "-05:00", a zone name, or nothing (taken as UTC, as is anything unknown).
    private fun offsetOf(zone: String): ZoneOffset {
        val text = zone.trim().lowercase()
        ZONES[text]?.let { return ZoneOffset.ofHours(it) }
        val numeric = NUMERIC_ZONE.matchEntire(text) ?: return ZoneOffset.UTC
        val (sign, hours, minutes) = numeric.destructured
        val total = (hours.toInt() * 60 + minutes.toInt()) * if (sign == "-") -1 else 1
        return if (total in -18 * 60..18 * 60) ZoneOffset.ofTotalSeconds(total * 60) else ZoneOffset.UTC
    }

    private fun isoStyle(text: String): Long? {
        val tries = listOf<(String) -> Long>(
            { OffsetDateTime.parse(it).toInstant().toEpochMilli() },
            { Instant.parse(it).toEpochMilli() },
            { LocalDateTime.parse(it).toInstant(ZoneOffset.UTC).toEpochMilli() },
            { LocalDate.parse(it).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() },
        )
        for (attempt in tries) {
            try {
                return attempt(text)
            } catch (e: DateTimeParseException) {
                continue
            }
        }
        return null
    }
}
