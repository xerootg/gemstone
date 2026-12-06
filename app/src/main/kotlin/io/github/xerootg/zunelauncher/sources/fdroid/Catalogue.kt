package io.github.xerootg.zunelauncher.sources.fdroid

import java.util.Locale

/**
 * What the lists, categories, search and the update check need of one app, held in memory for
 * every app ([update] is the version it would be updated to, [sourceCode] where its source is); the rest
 * (description, version, screenshots) stays on disk at [offset], [length] bytes long, and is read
 * only for the one app whose page is open.
 */
data class CatalogueEntry(
    val id: String,
    val name: String,
    val summary: String,
    val icon: String?,
    val added: Long,
    val updated: Long,
    val categories: List<String>,
    val author: String?,
    val offset: Long = 0,
    val length: Int = 0,
    val update: OfferedVersion? = null,
    val sourceCode: String? = null,
)

/** What the update check needs of the version an app would be updated to: its name, number and signers. */
data class OfferedVersion(val name: String, val code: Long, val signers: List<String>)

/** The kept copy as the provider reads it: the head and every app's [CatalogueEntry], and how to read one app in full. */
class Catalogue(val head: CatalogueHead, val entries: List<CatalogueEntry>, private val read: (CatalogueEntry) -> CatalogueApp?) {
    val byId: Map<String, CatalogueEntry> = entries.associateBy { it.id }

    val recentlyUpdated: List<CatalogueEntry> by lazy { entries.sortedWith(compareByDescending<CatalogueEntry> { it.updated }.thenBy { it.name.lowercase(Locale.ROOT) }) }
    val newlyAdded: List<CatalogueEntry> by lazy { entries.sortedWith(compareByDescending<CatalogueEntry> { it.added }.thenBy { it.name.lowercase(Locale.ROOT) }) }

    /** The categories that have apps in them, by name, as id and name. */
    val categories: List<Pair<String, String>> by lazy {
        entries.flatMapTo(HashSet()) { it.categories }
            .map { it to (head.categories[it] ?: it) }
            .sortedBy { it.second.lowercase(Locale.ROOT) }
    }

    fun inCategory(id: String): List<CatalogueEntry> = entries.filter { id in it.categories }.sortedBy { it.name.lowercase(Locale.ROOT) }

    fun search(query: String): List<CatalogueEntry> = searchEntries(entries, query)

    fun app(id: String): CatalogueApp? = byId[id]?.let(read)
}

/**
 * The apps that match every word of [query] in their name, summary or package name, without regard
 * to case. Those whose name is the query come first, then those whose name starts with it, then
 * those whose name holds every word, then the rest, each group by name.
 */
fun searchEntries(entries: List<CatalogueEntry>, query: String): List<CatalogueEntry> {
    val whole = query.trim().lowercase(Locale.ROOT)
    val words = whole.split(SPACE).filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    return entries.mapNotNull { entry ->
        val name = entry.name.lowercase(Locale.ROOT)
        val text = "$name\n${entry.summary.lowercase(Locale.ROOT)}\n${entry.id.lowercase(Locale.ROOT)}"
        if (!words.all { it in text }) return@mapNotNull null
        val rank = when {
            name == whole -> 0
            name.startsWith(whole) -> 1
            words.all { it in name } -> 2
            else -> 3
        }
        Triple(rank, name, entry)
    }.sortedWith(compareBy<Triple<Int, String, CatalogueEntry>> { it.first }.thenBy { it.second }).map { it.third }
}

/** Whether the catalogue's version [offered] is newer than the [installed] one, both as version codes. */
fun isNewer(offered: Long?, installed: Long?): Boolean = offered != null && installed != null && offered > installed

private val SPACE = Regex("\\s+")
