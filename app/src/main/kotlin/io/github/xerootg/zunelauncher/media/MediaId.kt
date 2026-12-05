package io.github.xerootg.zunelauncher.media

/**
 * Names one item in one source. The source is part of the id so that two sources can both
 * have an album "42" and the player, the queue and saved lists never confuse them.
 *
 * The text form is `source:kind:key`. Source names and kinds never contain a colon; the key
 * is whatever the source uses (a MediaStore row id, a server's opaque id) and may contain
 * anything, so it always comes last.
 */
data class MediaId(val source: String, val kind: Kind, val key: String) {
    enum class Kind(val tag: String) {
        Artist("artist"),
        Album("album"),
        Track("track"),
        Genre("genre"),
        Video("video"),
        Show("show"),
        Season("season"),
        Book("book"),
        Podcast("podcast"),
        Episode("episode"),
    }

    init {
        require(source.isNotEmpty() && ':' !in source) { "bad source name: $source" }
    }

    val encoded: String get() = "$source:${kind.tag}:$key"

    override fun toString() = encoded

    companion object {
        fun decode(text: String): MediaId? {
            val parts = text.split(':', limit = 3)
            if (parts.size != 3 || parts[0].isEmpty()) return null
            val kind = Kind.entries.firstOrNull { it.tag == parts[1] } ?: return null
            return MediaId(parts[0], kind, parts[2])
        }
    }
}
