package io.github.xerootg.gemstone.clock

import java.util.Locale

/**
 * How the clock writes the times it counts down and up, in figures that never take the locale's
 * other digits, and how long a time is in words for a screen reader or a list. Pure, so it can be
 * checked without a phone.
 */
object ClockText {
    /**
     * A timer's time left, as m:ss, or h:mm:ss from an hour. Rounded up to the second still to
     * come, so a five-minute timer starts on 5:00 and reads 0:00 only once it is over.
     */
    fun countdown(ms: Long): String {
        val seconds = (ms.coerceAtLeast(0L) + 999) / 1000
        return if (seconds >= 3600) "${seconds / 3600}:${two(seconds % 3600 / 60)}:${two(seconds % 60)}" else "${seconds / 60}:${two(seconds % 60)}"
    }

    /** A stopwatch's reading, as m:ss.cc, or h:mm:ss.cc from an hour. */
    fun stopwatch(ms: Long): String {
        val whole = ms.coerceAtLeast(0L) / 10
        val seconds = whole / 100
        val top = if (seconds >= 3600) "${seconds / 3600}:" else ""
        val minutes = if (seconds >= 3600) two(seconds % 3600 / 60) else (seconds / 60).toString()
        return "$top$minutes:${two(seconds % 60)}.${two(whole % 100)}"
    }

    /**
     * How long [ms] is, in words: "45 seconds", "5 minutes", "1 hour 30 minutes". Rounded to the
     * second, and never shorter than one.
     */
    fun length(ms: Long): String {
        val seconds = (ms.coerceAtLeast(0L) + 500) / 1000
        val words = ArrayList<String>(3)
        if (seconds >= 3600) words += count(seconds / 3600, "hour")
        if (seconds % 3600 >= 60) words += count(seconds % 3600 / 60, "minute")
        if (seconds % 60 > 0 || words.isEmpty()) words += count(seconds % 60, "second")
        return words.joinToString(" ")
    }

    private fun two(n: Long): String = String.format(Locale.ROOT, "%02d", n)

    private fun count(n: Long, thing: String): String = "$n $thing${if (n == 1L) "" else "s"}"
}
