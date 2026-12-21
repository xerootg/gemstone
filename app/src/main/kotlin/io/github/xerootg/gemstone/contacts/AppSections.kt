package io.github.xerootg.gemstone.contacts

import io.github.xerootg.gemstone.chats.ChatApp
import io.github.xerootg.gemstone.chats.ChatLink
import io.github.xerootg.gemstone.chats.linksFor

/**
 * One app's page among the contacts: the people it reaches ([contactIds], from the address book)
 * and the conversation links the owner pinned in it ([links]), under the app's own [label].
 */
class AppSection(val pkg: String, val label: String, val contactIds: Set<Long>, val links: List<ChatLink>)

/**
 * The apps that have something to show among the contacts: those reaching at least one of [reach]'s
 * people, and those holding a saved link of [links] that opens in them, in the order of their
 * labels. [nameOf] gives an installed app's name and [installed] says whether a package is on the
 * phone and on; an app that is neither has no page, so no row is listed that could not be opened.
 * A link shows on the page of the package it was added from (see [linksFor]). When [known] is
 * given, only those contact ids count as people, so no page is listed for people the list does not
 * hold (a nameless contact, or one not read yet).
 */
fun appSections(
    reach: Map<String, Set<Long>>,
    links: List<ChatLink>,
    nameOf: (String) -> String?,
    installed: (String) -> Boolean,
    known: Set<Long>? = null,
): List<AppSection> {
    val linked = ChatApp.entries.flatMap { chat -> chat.packages.filter(installed).map { it to linksFor(links, chat, it, installed) } }.toMap()
    return (reach.keys + linked.keys)
        .distinct()
        .filter(installed)
        .mapNotNull { pkg ->
            val people = reach[pkg].orEmpty().let { if (known == null) it else it.filterTo(HashSet()) { id -> id in known } }
            val saved = linked[pkg].orEmpty()
            if (people.isEmpty() && saved.isEmpty()) null else AppSection(pkg, nameOf(pkg) ?: pkg, people, saved)
        }
        .sortedBy { it.label.lowercase() }
}
