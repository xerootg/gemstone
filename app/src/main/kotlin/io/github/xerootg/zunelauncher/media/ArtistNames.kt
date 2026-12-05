package io.github.xerootg.zunelauncher.media

import java.util.Locale

/**
 * When two names are the same artist, album or song. Names are compared as they read, not as
 * they are typed: case, spacing and punctuation do not count, nor does a leading "the", so
 * "The Beatles", "beatles" and "Beatles!" agree, while "Ten Years" and "10 Years" do not.
 */
object ArtistNames {
    /** [name] as it is compared: lower case, without a leading "the", with nothing but its letters and digits. */
    fun normalise(name: String): String {
        val lower = name.trim().lowercase(Locale.ROOT)
        val bare = LeadingThe.find(lower)?.let { lower.substring(it.range.last + 1) }?.takeIf { it.any(Char::isLetterOrDigit) } ?: lower
        return bare.filter(Char::isLetterOrDigit)
    }

    fun same(a: String, b: String): Boolean = normalise(a).let { it.isNotEmpty() && it == normalise(b) }

    /**
     * The one of [found] named [wanted], or null when none is, or when more than one is: two
     * artists sharing a name cannot be told apart by it, and guessing could show one artist's
     * biography on another's page.
     */
    fun <T> pick(wanted: String, found: List<T>, nameOf: (T) -> String): T? =
        found.filter { same(wanted, nameOf(it)) }.singleOrNull()

    // "The" followed by anything that is not a letter or digit: "The Who", "The-Dream".
    private val LeadingThe = Regex("""^the[^\p{L}\p{N}]+""")
}
