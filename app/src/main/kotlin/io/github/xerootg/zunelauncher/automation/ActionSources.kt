package io.github.xerootg.zunelauncher.automation

import kotlinx.coroutines.flow.Flow

/** One section of the automation page: its [title], and the [source] whose rows fill it. */
data class Section(val source: String, val title: String)

/**
 * One kind of action the launcher knows, set up or not: everything the page and home need of
 * it without asking any server. The page's sections, the section an action lives in and what a
 * pin stands for all come from here, so a further kind joins by adding a source, and the page
 * shows its actions through the generic section until it has one of its own. Setting a kind up
 * (signing in, choosing, adding) is done in settings, never on the page.
 */
interface ActionSource {
    /** The provider part of every action id it hands out. */
    val id: String

    /** Its provider once set up, else null. Firing goes only through this. */
    val provider: ActionProvider?

    /**
     * The sections it fills now: only those with something the owner chose, ready to use, plus
     * the one holding its action [visiting] (a key, or null) when the page is opened at it, so
     * a pin still leads somewhere. None while it is not set up.
     */
    fun sections(visiting: String?): List<Section>

    /** The title of the section its action [key] lives in, or null for its first. */
    fun sectionOf(key: String): String? = null

    /** What a pin to its action [key], pinned under [name], stands for now; never a network call. */
    fun pinned(key: String, name: String): Pinned

    /** Gives a new value whenever what [sections] or [pinned] answer may have changed. */
    val updates: Flow<Any?>
}

/**
 * The page's sections, from every source in its order, opened at the action with id [focus];
 * empty when nothing is chosen yet.
 */
fun pageSections(sources: List<ActionSource>, focus: String?): List<Section> = sources.flatMap { source ->
    source.sections(focus?.takeIf { it.substringBefore(':') == source.id }?.substringAfter(':'))
}

/** Where in [sections] the action with id [focus] lives, or the first section. */
fun sectionIndex(focus: String?, sections: List<Section>, sources: List<ActionSource>): Int {
    if (focus == null) return 0
    val source = sources.firstOrNull { it.id == focus.substringBefore(':') } ?: return 0
    val title = source.sectionOf(focus.substringAfter(':'))
    val at = sections.indexOfFirst { it.source == source.id && (title == null || it.title == title) }
    return at.coerceAtLeast(0)
}
