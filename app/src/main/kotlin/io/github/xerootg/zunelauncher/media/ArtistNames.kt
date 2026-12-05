package io.github.xerootg.zunelauncher.media

import java.text.Normalizer
import java.util.Locale

/**
 * When two names are the same artist, album or song. Names are compared as they read, not as
 * they are typed: case, spacing, punctuation and accents do not count, nor does a leading "the",
 * so "The Beatles", "beatles" and "Beatles!" agree, as do "Sigur Rós" and "Sigur Ros" (tags
 * often lose their accents), while "Ten Years" and "10 Years" do not.
 */
object ArtistNames {
    /** [name] as it is compared: lower case, unaccented, without a leading "the", with nothing but its letters and digits. */
    fun normalise(name: String): String {
        // Taken apart into letters and their marks, so an accent written either way is dropped.
        val lower = Marks.replace(Normalizer.normalize(name.trim(), Normalizer.Form.NFKD), "").lowercase(Locale.ROOT)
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

    /**
     * Whether [name] stands in for an artist nobody named: blank, the library's own word for an
     * untagged artist, or the like from a server. Such a name is no one in particular, so a
     * catalogue's artist who happens to be called that must never be taken for them.
     */
    fun placeholder(name: String): Boolean = normalise(name).let { it.isEmpty() || it in Placeholders }

    private val Marks = Regex("""\p{M}+""")

    // "The" followed by anything that is not a letter or digit: "The Who", "The-Dream".
    private val LeadingThe = Regex("""^the[^\p{L}\p{N}]+""")

    // As normalised: "unknown", "[Unknown Artist]", "Various Artists". After the patterns above,
    // which normalising needs.
    private val Placeholders = setOf(normalise(LocalLibrary.UNKNOWN), "unknownartist", "variousartists")
}
