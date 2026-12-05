package io.github.xerootg.zunelauncher.sources.fdroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class CatalogueTest {
    private fun entry(id: String, name: String, summary: String = "", added: Long = 0, updated: Long = 0) =
        CatalogueEntry(id, name, summary, null, added, updated, emptyList(), null)

    private val entries = listOf(
        entry("org.a.notepad", "Notepad", "Plain notes"),
        entry("org.b.notes", "Notes", "Write it down"),
        entry("org.c.markor", "Markor", "Markdown notes and to-do lists"),
        entry("org.d.calc", "Calculator", "Sums"),
        entry("org.e.quicknotes", "Quick Notes Widget", "A widget"),
    )

    @Test
    fun searchRanksTheExactNameThenNamesStartingWithItThenNamesHoldingIt() {
        assertEquals(listOf("Notes", "Quick Notes Widget", "Markor", "Notepad"), searchEntries(entries, "notes").map { it.name })
        assertEquals(listOf("Notepad", "Notes", "Quick Notes Widget", "Markor"), searchEntries(entries, "Note").map { it.name })
    }

    @Test
    fun searchNeedsEveryWordAndIgnoresCase() {
        assertEquals(listOf("Markor"), searchEntries(entries, "MARKDOWN to-do").map { it.name })
        assertEquals(listOf("Calculator"), searchEntries(entries, "org.d").map { it.name })
        assertEquals(emptyList<CatalogueEntry>(), searchEntries(entries, "   "))
        assertEquals(emptyList<CatalogueEntry>(), searchEntries(entries, "notes spreadsheet"))
    }

    @Test
    fun anUpdateIsOfferedOnlyForANewerVersion() {
        assertTrue(isNewer(31, 30))
        assertFalse(isNewer(30, 30))
        assertFalse(isNewer(29, 30))
        assertFalse(isNewer(null, 30))
        assertFalse(isNewer(31, null))
    }

    @Test
    fun theKeptCopyListsAppsAndReadsOneInFull() {
        val (head, apps) = FdroidCanned.parse()
        val store = CatalogueStore(Files.createTempDirectory("catalogue").toFile())
        assertNull(store.load())
        store.begin().apply { apps.forEach(::app) }.commit(head)
        val catalogue = store.load()!!
        assertEquals(head, catalogue.head)
        assertEquals(listOf("org.example.calculator", "org.example.notes", "org.example.armonly"), catalogue.recentlyUpdated.map { it.id })
        assertEquals(listOf("org.example.calculator", "org.example.armonly", "org.example.notes"), catalogue.newlyAdded.map { it.id })
        assertEquals(listOf("Games" to "Games", "Writing" to "Schreiben", "System" to "System"), catalogue.categories)
        assertEquals(listOf("Beispiel-Notizen", "Calculator"), catalogue.inCategory("System").map { it.name })
        assertEquals(apps.first { it.id == "org.example.notes" }, catalogue.app("org.example.notes"))
        assertEquals(apps.first { it.id == "org.example.calculator" }, catalogue.app("org.example.calculator"))
        assertNull(catalogue.app("org.example.missing"))
        assertEquals(listOf("Beispiel-Notizen", "Calculator"), catalogue.search("notes").map { it.name })
    }

    @Test
    fun anAbandonedCopyLeavesTheKeptOne() {
        val (head, apps) = FdroidCanned.parse()
        val store = CatalogueStore(Files.createTempDirectory("catalogue").toFile())
        store.begin().apply { apps.forEach(::app) }.commit(head)
        store.begin().apply { app(apps.first()) }.abandon()
        assertEquals(3, store.load()!!.entries.size)
    }

    @Test
    fun whatAnAppCanReachIsSaidInPlainWords() {
        assertEquals(
            listOf("the internet", "the camera", "your files and media", "read logs"),
            accessWords(
                listOf(
                    "android.permission.READ_LOGS", "android.permission.CAMERA", "android.permission.WAKE_LOCK",
                    "android.permission.INTERNET", "android.permission.READ_MEDIA_IMAGES", "android.permission.READ_EXTERNAL_STORAGE",
                    "org.example.notes.permission.OWN", "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
                    "android.permission.MODIFY_AUDIO_SETTINGS",
                ),
            ),
        )
    }

    @Test
    fun aWarningReadsAsItsNameAndReason() {
        val head = CatalogueHead(0, warnings = mapOf("Tracking" to WarningName("Tracking", "This app tracks and reports your activity")))
        assertEquals("Tracking: Sends crash reports", FdroidMarket.warningLine(Warning("Tracking", "Sends crash reports"), head))
        assertEquals("Tracking: This app tracks and reports your activity", FdroidMarket.warningLine(Warning("Tracking"), head))
        assertEquals("Ads", FdroidMarket.warningLine(Warning("Ads"), head))
    }
}
