package io.github.xerootg.zunelauncher.backup

/** What an export's passphrase must be, and a one-line hint at how hard it is to guess. */
object Passphrase {
    /** The fewest characters taken. */
    const val SHORTEST = 12

    /** At this length and beyond, with enough different characters, it counts as strong. */
    private const val STRONG = 20

    /** Fewer different characters than this reads as one key held down, or a word repeated. */
    private const val VARIED = 6

    /** How [typed] stands, in one line. */
    fun hint(typed: CharSequence): String {
        val varied = typed.toSet().size >= VARIED
        return when {
            typed.isEmpty() -> "at least $SHORTEST characters: a few unrelated words work well"
            typed.length < SHORTEST -> "too short: ${SHORTEST - typed.length} more characters at least"
            !varied -> "too repetitive: use different words"
            typed.length < STRONG -> "fair: another word or two makes it much harder to guess"
            else -> "strong"
        }
    }

    /** Whether [typed] is too short or too repetitive to use, which the hint already says. */
    fun weak(typed: CharSequence) = typed.length < SHORTEST || typed.toSet().size < VARIED

    /** What stops [typed] and [again] being used, or null when nothing does. */
    fun problem(typed: CharSequence, again: CharSequence): String? = when {
        typed.length < SHORTEST -> "the passphrase needs at least $SHORTEST characters"
        typed.toSet().size < VARIED -> "the passphrase is too repetitive"
        again.isEmpty() -> "type the passphrase again below it"
        !typed.contentEquals(again) -> "the two passphrases are not the same"
        else -> null
    }
}
