package io.github.xerootg.zunelauncher.sources

/**
 * Show notes as plain text: feeds carry them in HTML, and servers keep them as the feed gave
 * them. Paragraphs and line breaks become new lines, other tags go, the common entities are
 * read, and runs of spaces close up.
 */
fun plainText(html: String): String = html
    .replace(Regex("(?i)<br\\s*/?>|</p>|</li>|</div>"), "\n")
    .replace(Regex("<[^>]*>"), "")
    .let(::withEntities)
    .lines()
    .map { it.replace(Regex("\\s+"), " ").trim() }
    .filter { it.isNotEmpty() }
    .joinToString("\n")

/** [text] with the common HTML entities read, for titles that carry them; one this app does not know stays as written. */
fun withEntities(text: String): String =
    text.replace(Regex("&(#\\d+|#x[0-9a-fA-F]+|[a-zA-Z]+);")) { entity(it.groupValues[1]) ?: it.value }

private fun entity(name: String): String? = when {
    name.startsWith("#x") || name.startsWith("#X") -> name.drop(2).toIntOrNull(16)?.let(::codePoint)
    name.startsWith("#") -> name.drop(1).toIntOrNull()?.let(::codePoint)
    else -> NAMED[name]
}

private fun codePoint(value: Int): String? = if (Character.isValidCodePoint(value)) String(Character.toChars(value)) else null

private val NAMED = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "hellip" to "…", "mdash" to "—", "ndash" to "–", "rsquo" to "’", "lsquo" to "‘", "rdquo" to "”", "ldquo" to "“")
