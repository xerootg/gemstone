package io.github.xerootg.zunelauncher.sources

/**
 * Servers send descriptions such as an artist's biography as HTML, often ending in a link to
 * read more elsewhere. Screens show plain text and open no links, so this keeps the words:
 * line and paragraph breaks become newlines, a "read more" link goes with its words (they
 * would only point at a link that is not there), every other tag goes, entities are decoded
 * once, and runs of spaces and blank lines are closed up, leaving one blank line between
 * paragraphs.
 */
fun plainText(markup: String): String = cleanLines(markup)
    .joinToString("\n")
    .replace(BLANK_LINES, "\n\n")
    .trim()

/**
 * An episode's show notes as plain text, cleaned as [plainText] cleans a description but packed
 * tighter for the small space they are shown in: every paragraph, line break, list item and
 * block on a line of its own, with no blank lines between them.
 */
fun plainNotes(markup: String): String = cleanLines(markup)
    .filter { it.isNotEmpty() }
    .joinToString("\n")

/** [text] with its entities decoded once, for names that carry them; one this app does not know stays as written. */
fun withEntities(text: String): String = ENTITY.replace(text) { match ->
    val body = match.groupValues[1]
    val code = when {
        body.startsWith("#x", ignoreCase = true) -> body.substring(2).toIntOrNull(16)
        body.startsWith("#") -> body.substring(1).toIntOrNull()
        else -> null
    }
    when {
        code != null && Character.isValidCodePoint(code) && code != 0 -> String(Character.toChars(code))
        code != null -> ""
        else -> NAMED[body] ?: match.value
    }
}

// The markup's words, line by line, each line's runs of space closed up and its ends trimmed.
private fun cleanLines(markup: String): List<String> = markup
    .replace(HIDDEN, "")
    .replace(READ_MORE, "")
    .replace(LINE_BREAK, "\n")
    .replace(PARAGRAPH_END, "\n\n")
    .replace(TAG, "")
    .let(::withEntities)
    .lines()
    .map { it.replace(SPACES, " ").trim() }

// The accented letters and signs of Latin-1, by name in code point order from 160; names are
// case-sensitive, as "Eacute" and "eacute" are two letters.
private val LATIN1 = """
    nbsp iexcl cent pound curren yen brvbar sect uml copy ordf laquo not shy reg macr
    deg plusmn sup2 sup3 acute micro para middot cedil sup1 ordm raquo frac14 frac12 frac34 iquest
    Agrave Aacute Acirc Atilde Auml Aring AElig Ccedil Egrave Eacute Ecirc Euml Igrave Iacute Icirc Iuml
    ETH Ntilde Ograve Oacute Ocirc Otilde Ouml times Oslash Ugrave Uacute Ucirc Uuml Yacute THORN szlig
    agrave aacute acirc atilde auml aring aelig ccedil egrave eacute ecirc euml igrave iacute icirc iuml
    eth ntilde ograve oacute ocirc otilde ouml divide oslash ugrave uacute ucirc uuml yacute thorn yuml
""".trim().split(Regex("\\s+")).mapIndexed { i, name -> name to (160 + i).toChar().toString() }.toMap()

private val NAMED = LATIN1 + mapOf(
    "OElig" to "Œ",
    "oelig" to "œ",
    "euro" to "€",
    "trade" to "™",
    "bull" to "•",
    "amp" to "&",
    "lt" to "<",
    "gt" to ">",
    "quot" to "\"",
    "apos" to "'",
    "nbsp" to " ",
    "ndash" to "–",
    "mdash" to "—",
    "hellip" to "…",
    "lsquo" to "‘",
    "rsquo" to "’",
    "ldquo" to "“",
    "rdquo" to "”",
)

private val HIDDEN = Regex("<(script|style)\\b[^>]*>.*?</\\1\\s*>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val READ_MORE = Regex("<a\\b[^>]*>\\s*read more\\b.*?</a\\s*>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
// A line break, and the end of a list item or a block, each end a line.
private val LINE_BREAK = Regex("<br\\s*/?>|</(li|div)\\s*>", RegexOption.IGNORE_CASE)
private val PARAGRAPH_END = Regex("</p\\s*>", RegexOption.IGNORE_CASE)
// Only what reads as a tag, so a bare "<" in the text does not eat all up to a later ">".
private val TAG = Regex("</?[a-zA-Z!][^>]*>")
private val ENTITY = Regex("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z][a-zA-Z0-9]{1,7});")
private val SPACES = Regex("[ \\t\\u00A0]+")
private val BLANK_LINES = Regex("\n{3,}")
