package io.github.xerootg.gemstone.data

/**
 * The parts of home's quick list, in the order they stand by default. [id] is how each is
 * stored, so a renamed or reordered entry here never changes what an older setting means;
 * [label] is its name on the settings page.
 */
enum class HomeSection(val id: String, val label: String) {
    Earbuds("earbuds", "audio devices"),
    Playing("playing", "now playing"),
    New("new", "new"),
    Pins("pins", "pins"),
    History("history", "history"),
    Today("today", "today"),
}

/** How the "new" part shows notifications: each app once with its newest, or each app folding out to all of its own. */
enum class NotesView(val id: String) {
    NewestPerApp("newest"),
    GroupedByApp("grouped"),
}

/**
 * The quick list's layout as plain settings text, read and written without a screen. Order and
 * folding are each kept as a line of section ids; anything this version does not know is
 * skipped, and a section the text leaves out keeps its default, so an older setting, or one
 * from a later version with more parts, still reads.
 */
object HomeSections {
    val DefaultOrder: List<HomeSection> = HomeSection.entries

    /**
     * The order in [stored]: the sections it names in its order, each once, then any it leaves
     * out, each put back just after the section it follows by default, so a part added later
     * turns up where it would by default rather than at the end.
     */
    fun order(stored: String?): List<HomeSection> {
        val named = ids(stored).distinct()
        if (named.isEmpty()) return DefaultOrder
        val order = named.toMutableList()
        for ((index, section) in DefaultOrder.withIndex()) {
            if (section in order) continue
            val after = DefaultOrder.take(index).lastOrNull { it in order }
            order.add(if (after == null) 0 else order.indexOf(after) + 1, section)
        }
        return order
    }

    fun folded(stored: String?): Set<HomeSection> = ids(stored).toSet()

    fun encode(sections: Iterable<HomeSection>): String = sections.joinToString(",") { it.id }

    /** [order] with [section] moved [by] places, held at either end. */
    fun moved(order: List<HomeSection>, section: HomeSection, by: Int): List<HomeSection> {
        val from = order.indexOf(section)
        if (from < 0) return order
        val to = (from + by).coerceIn(0, order.lastIndex)
        return order.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** [folded] with [section] folded if it was open, open if it was folded. */
    fun toggled(folded: Set<HomeSection>, section: HomeSection): Set<HomeSection> =
        if (section in folded) folded - section else folded + section

    fun notesView(stored: String?): NotesView = NotesView.entries.firstOrNull { it.id == stored } ?: NotesView.NewestPerApp

    private fun ids(stored: String?): List<HomeSection> =
        stored.orEmpty().split(',').mapNotNull { id -> HomeSection.entries.firstOrNull { it.id == id.trim() } }
}
