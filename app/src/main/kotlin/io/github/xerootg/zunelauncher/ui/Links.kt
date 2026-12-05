package io.github.xerootg.zunelauncher.ui

// Finding web addresses in plain text and giving long ones sensible places to break, kept free of
// Android so it can be tested.

/** A run of a description: plain words, or a web address shown as [shown] that opens [target]. */
sealed interface NotePiece {
    data class Words(val text: String) : NotePiece
    data class Link(val shown: String, val target: String) : NotePiece
}

// An address starts with its scheme or with "www." and runs to the next space or quote.
private val Address = Regex("""(?i)\b(?:https?://|www\.)[^\s<>"]+""")

// Punctuation that ends a sentence or closes a quotation rather than an address, typographic
// closing quotes among it.
private const val Trailing = ".,;:!?'\u2019\u201D\u00BB"

/**
 * Splits [text] into words and web addresses. An address loses the punctuation a sentence put
 * after it, and a closing bracket it does not open; one written without its scheme opens over
 * https. Only http and https addresses are found, so a description can open nothing but a web page.
 */
fun splitLinks(text: String): List<NotePiece> {
    val pieces = mutableListOf<NotePiece>()
    var at = 0
    for (match in Address.findAll(text)) {
        val address = trimAddress(match.value)
        if (match.range.first > at) pieces += NotePiece.Words(text.substring(at, match.range.first))
        val target = if (address.startsWith("www.", ignoreCase = true)) "https://$address" else address
        pieces += NotePiece.Link(address, target)
        at = match.range.first + address.length
    }
    if (at < text.length) pieces += NotePiece.Words(text.substring(at))
    return pieces
}

// The bracket counts are taken once and lowered as brackets come off the end, so a run of
// closing brackets costs no more than the address's length.
private fun trimAddress(raw: String): String {
    var opens = raw.count { it == '(' }
    var closes = raw.count { it == ')' }
    var squareOpens = raw.count { it == '[' }
    var squareCloses = raw.count { it == ']' }
    var end = raw.length
    while (end > 0) {
        val last = raw[end - 1]
        val unopened = (last == ')' && opens < closes) || (last == ']' && squareOpens < squareCloses)
        if (last !in Trailing && !unopened) break
        when (last) {
            ')' -> closes--
            ']' -> squareCloses--
        }
        end--
    }
    return raw.substring(0, end)
}

/** A place a line may break that draws nothing. */
private const val BreakHere = '\u200B'

/**
 * [address] with places to break a line added where a reader expects one: after each slash of
 * its path, and before the marks that start its query and each part of it. The scheme's own
 * slashes stay together. Without them a long address breaks wherever the line runs out, leaving
 * lines of stray fragments.
 */
fun breakable(address: String): String {
    val schemeEnd = address.indexOf("://").let { if (it < 0) 0 else it + 3 }
    val out = StringBuilder(address.length + 16)
    address.forEachIndexed { i, c ->
        if (i > schemeEnd && c in "?&#") out.append(BreakHere)
        out.append(c)
        if (i >= schemeEnd && c == '/' && i < address.lastIndex) out.append(BreakHere)
    }
    return out.toString()
}
