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
 *
 * The page shows only what the owner chose, and keeping to that is each source's part: its
 * [sections] name only sections with something chosen, and the generic section lists everything
 * the provider's actions() returns, so a source shown through it has a provider that lists only
 * the chosen actions.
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

/**
 * The line under the automation page's one row when no source has a section, saying why: a
 * saved list (named by [unreadable]) cannot be read, the saved Home Assistant server cannot be
 * used ([haFailed]), or it is signed out with its choices kept for signing in again. Only
 * otherwise is it that nothing was chosen yet, so an owner is never told to set up again what is
 * only out of reach.
 */
fun nothingShownLine(unreadable: String?, haFailed: Boolean, haSignedOutWithChoices: Boolean): String = when {
    unreadable != null -> "the saved $unreadable could not be read: tap for what to do in settings"
    haFailed -> "home assistant cannot be used right now: tap to see why in settings"
    haSignedOutWithChoices -> "home assistant is signed out: tap to sign in again in settings"
    else -> "nothing is chosen yet: tap to set up automation in settings"
}
