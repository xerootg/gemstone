package io.github.xerootg.zunelauncher.data

/**
 * The owner's choices about apps as stored in preferences: their own names for apps, and which
 * apps are hidden, both by app key ("package/activity#profile"). Each is one string of lines;
 * preferences that hold neither read as no names and nothing hidden.
 */
object AppChoices {
    const val KEY_NAMES = "appNames"
    const val KEY_HIDDEN = "hiddenApps"

    /** Reads the names from [stored], everything the preferences hold; a line that makes no sense is passed over. */
    fun names(stored: Map<String, *>): Map<String, String> =
        lines(stored[KEY_NAMES]).mapNotNull { line ->
            // A key never holds '|', so the first one ends it and the name may hold any.
            val parts = line.split('|', limit = 2)
            if (parts.size == 2 && parts[0].isNotEmpty() && parts[1].isNotBlank()) parts[0] to parts[1] else null
        }.toMap()

    fun hidden(stored: Map<String, *>): Set<String> = lines(stored[KEY_HIDDEN]).toSet()

    fun encodeNames(names: Map<String, String>): String =
        names.entries.sortedBy { it.key }.joinToString("\n") { "${it.key}|${it.value}" }

    fun encodeHidden(hidden: Set<String>): String = hidden.sorted().joinToString("\n")

    /** The longest name kept: far more than a row shows, enough for any name meant as one. */
    const val MAX_NAME = 80

    /**
     * A typed name as it is kept: on one line, without control characters or runs of spaces,
     * trimmed, and at most [MAX_NAME] characters. Empty means the app's own name; so does the
     * app's own name typed back.
     */
    fun cleanName(typed: String, own: String): String {
        // Compared before cleaning, so an untouched name with odd spacing or great length is
        // still taken as the app's own.
        if (typed == own) return ""
        val name = typed.map { if (it.isISOControl() || it.isWhitespace()) ' ' else it }.joinToString("")
            .replace(Spaces, " ").trim().take(MAX_NAME)
            // Never half of a character that takes two, such as most emoji.
            .let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }.trim()
        return if (name == own) "" else name
    }

    /** Whether the app key [key] is a launcher entry of [pkg] in the profile with serial [serial]. */
    fun belongsTo(key: String, pkg: String, serial: Long): Boolean = key.startsWith("$pkg/") && key.endsWith("#$serial")

    /**
     * Every shortcut id of [appKey]'s app and profile this launcher keeps: those pinned on [home]
     * and those [chosen] as actions (app key to shortcut id). The system keeps one set of pinned
     * shortcuts per app and profile and replaces it whole, so it is always told all of them.
     */
    fun keptShortcuts(appKey: String, home: List<Pin.Shortcut>, chosen: List<Pair<String, String>>): List<String> {
        val pkg = appKey.substringBefore('/')
        val serial = appKey.substringAfterLast('#').toLongOrNull() ?: return emptyList()
        val pinned = home.filter { belongsTo(it.appKey, pkg, serial) }.map { it.id }
        return (pinned + chosen.filter { belongsTo(it.first, pkg, serial) }.map { it.second }).distinct()
    }

    private val Spaces = Regex(" {2,}")

    private fun lines(value: Any?): List<String> = (value as? String).orEmpty().split('\n').filter { it.isNotEmpty() }
}
