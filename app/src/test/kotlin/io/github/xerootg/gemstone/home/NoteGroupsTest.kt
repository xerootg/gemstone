package io.github.xerootg.gemstone.home

import io.github.xerootg.gemstone.apps.summarize
import io.github.xerootg.gemstone.data.Note
import org.junit.Assert.assertEquals
import org.junit.Test

class NoteGroupsTest {
    private fun note(key: String, time: Long, title: String = key, text: String = "") = Note(key, title, text, time)

    @Test
    fun severalFromOneAppAreOneGroupNewestFirstWithTheirCount() {
        val groups = noteGroups(
            mapOf(
                "chat#0" to listOf(note("a", 10), note("b", 30), note("c", 20)),
                "mail#0" to listOf(note("m", 25)),
            ),
        )
        assertEquals(listOf("chat#0", "mail#0"), groups.map { it.owner })
        assertEquals(3, groups[0].count)
        assertEquals(listOf("b", "c", "a"), groups[0].notes.map { it.key })
    }

    @Test
    fun anAppWithOneNotificationIsAGroupOfOne() {
        val groups = noteGroups(mapOf("mail#0" to listOf(note("m", 5, "invoice", "due friday"))))
        assertEquals(1, groups.single().count)
        assertEquals("1 notification", notificationCount(groups.single().count))
        assertEquals("4 notifications", notificationCount(4))
    }

    @Test
    fun appsGoNewestFirstAndAnAppWithNothingIsLeftOut() {
        val groups = noteGroups(
            mapOf(
                "old#0" to listOf(note("o", 1)),
                "empty#0" to emptyList(),
                "new#0" to listOf(note("n", 9)),
                "mid#10" to listOf(note("x", 2), note("y", 5)),
            ),
        )
        assertEquals(listOf("new#0", "mid#10", "old#0"), groups.map { it.owner })
    }

    @Test
    fun newestPerAppStillCarriesTheNewestAndHowManyMore() {
        // The order and line the quick list showed before grouping could be chosen.
        val notes = mapOf(
            "chat#0" to listOf(note("b", 30, "ana", "lunch?"), note("a", 10, "ben", "hi")),
            "mail#0" to listOf(note("m", 40, "invoice", "")),
        )
        val before = notes.entries.sortedByDescending { it.value.first().time }.map { it.key }
        val groups = noteGroups(notes)
        assertEquals(before, groups.map { it.owner })
        assertEquals("ana: lunch?  +1", summarize(groups.single { it.owner == "chat#0" }.notes))
        assertEquals("invoice", summarize(groups.single { it.owner == "mail#0" }.notes))
    }
}
