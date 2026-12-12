package io.github.xerootg.gemstone.net

/** The one line every screen uses to say the phone has no network. */
const val OFFLINE = "offline"

/** The one line every screen uses to say a server did not answer. */
const val UNREACHABLE = "server unreachable"

/** How long ago [then] was, as the lines say it: "moments", "5 min", "2 h", "3 days". */
fun agoWords(then: Long, now: Long): String {
    val minutes = ((now - then).coerceAtLeast(0)) / 60_000
    return when {
        minutes < 1 -> "moments"
        minutes < 60 -> "$minutes min"
        minutes < 48 * 60 -> "${minutes / 60} h"
        else -> "${minutes / (24 * 60)} days"
    }
}

/**
 * The line for a list shown from what was kept because [why] (offline, server unreachable):
 * "offline · showing what was saved 2 h ago", or just [why] when nothing was kept, or when it is
 * not known when it was ([savedAt] null).
 */
fun keptLine(why: String, savedAt: Long?, now: Long): String =
    if (savedAt == null) why else "$why · showing what was saved ${agoWords(savedAt, now)} ago"
