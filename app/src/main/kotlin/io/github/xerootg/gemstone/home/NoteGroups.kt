package io.github.xerootg.gemstone.home

import io.github.xerootg.gemstone.data.Note

/** One app's current notifications on the quick list: its owner key and the notifications, newest first. */
class NoteGroup(val owner: String, val notes: List<Note>) {
    val count: Int get() = notes.size
}

/**
 * The apps with something new, the one with the newest notification first, each with its own
 * notifications newest first. Both ways of showing the "new" part list the apps in this order;
 * only what a row carries differs. An app with nothing left is not listed.
 */
fun noteGroups(notes: Map<String, List<Note>>): List<NoteGroup> =
    notes.mapNotNull { (owner, list) -> list.takeIf { it.isNotEmpty() }?.let { NoteGroup(owner, it.sortedByDescending(Note::time)) } }
        .sortedByDescending { it.notes.first().time }

/** "1 notification", "4 notifications": the line under an app's row while its notifications are grouped. */
fun notificationCount(count: Int): String = if (count == 1) "1 notification" else "$count notifications"
