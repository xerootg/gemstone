package io.github.xerootg.gemstone.settings

import io.github.xerootg.gemstone.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every row on the settings pages that opens a page is a [SettingLink], so the page's header
 * grows out of the tapped name where that name is its header word; the pages pass on an opener
 * that keeps the place rather than one that drops it; and a link whose name is not the header
 * word of any page says which word heads the page it opens, so its name is never swapped for
 * another word.
 */
class SettingLinkAdoptionTest {
    private val root = File("src/main/kotlin/io/github/xerootg/gemstone")

    // The settings pages, and the parts of other pages that settings shows.
    private val pages = root.resolve("settings").listFiles { f -> f.extension == "kt" }!!.toList() + listOf(
        root.resolve("chats/ChatLinkScreens.kt"),
        root.resolve("automation/HaSections.kt"),
        root.resolve("automation/WebHookScreens.kt"),
        root.resolve("automation/CommandScreens.kt"),
    )

    /** Each call of [name] in [source]: its argument list, and the text just after it. */
    private fun calls(source: String, name: String): List<Pair<String, String>> {
        val found = mutableListOf<Pair<String, String>>()
        var at = source.indexOf("$name(")
        while (at >= 0) {
            val start = at + name.length + 1
            val end = closing(source, start)
            found += source.substring(start, end - 1) to source.substring(end).trimStart().take(120)
            at = source.indexOf("$name(", end)
        }
        return found
    }

    /** The text of each SettingRow call's trailing lambda. */
    private fun rowLambdas(source: String): List<String> = calls(source, "SettingRow").map { it.second }.filter { it.startsWith("{") }

    @Test
    fun noSettingRowOpensAPageWithoutItsName() {
        // SettingLink itself is a SettingRow that opens with the name's place.
        val opening = Regex("""^\{\s*(on)?[oO]pen\((?!word\?\.origin\(\))""")
        val offenders = pages.flatMap { file -> rowLambdas(file.readText()).filter { opening.containsMatchIn(it) }.map { "${file.name}: $it" } }
        assertEquals(emptyList<String>(), offenders)
    }

    @Test
    fun theSettingsPagesOpenersKeepTheTappedPlace() {
        for (file in pages) {
            val text = file.readText()
            // The automation sections the automation page itself shows keep the plain opener; only
            // the parts settings shows are checked.
            val settingsParts = if (file.parentFile.name == "settings") listOf(text) else settingsFunctions(text)
            for (part in settingsParts) assertTrue("${file.name} drops the tapped place", "(Screen) -> Unit" !in part)
        }
    }

    @Test
    fun aLinkNamedOtherThanAnyPageSaysWhichWordHeadsItsPage() {
        val headers = headerWords()
        val offenders = pages.flatMap { file ->
            linkCalls(file.readText())
                .filter { "title =" !in it }
                .mapNotNull { Regex("""^\s*"([^"]*)"""").find(it)?.groupValues?.get(1) }
                .filter { it !in headers }
                .map { "${file.name}: $it" }
        }
        assertEquals(emptyList<String>(), offenders)
    }

    @Test
    fun theSettingsListNamesEachPageByItsHeaderWord() {
        for (entry in SettingsEntries.filterIsInstance<SettingsEntry.Opens>()) {
            val screen = entry.screen
            val title = if (screen is Screen.Setting) screen.page.title else "media sources"
            assertEquals(title, entry.name)
        }
        assertTrue("media sources" in headerWords())
    }

    /** Every header word written out where a page is put up, and every settings page's. */
    private fun headerWords(): Set<String> {
        val written = Regex("""(?:GemScreen|SettingPageFrame|CommandFormFrame)\((?:\s*app, kind,)?\s*(?:[\w.?]+\s*\?:\s*)?"([^"]*)"""")
        val all = root.walkTopDown().filter { it.extension == "kt" }.flatMap { file -> written.findAll(file.readText()).map { it.groupValues[1] } }
        return (all + SettingPage.entries.map { it.title }).toSet()
    }

    /** The argument list of each SettingLink call. */
    private fun linkCalls(source: String): List<String> = calls(source, "SettingLink").map { it.first }

    // The signatures of the functions of a shared file that only settings shows: their names end
    // in "Settings". Each runs to its matching bracket, so an opener's own brackets stay inside.
    private fun settingsFunctions(text: String): List<String> =
        Regex("""fun (<[^>]*> )?\w+Settings\(""").findAll(text).map { text.substring(it.range.first, closing(text, it.range.last + 1)) }.toList().also {
            assertTrue("no settings part found", it.isNotEmpty())
        }

    /** Where the bracket opened just before [from] closes, just past it. */
    private fun closing(text: String, from: Int): Int {
        var i = from
        var depth = 1
        while (depth > 0 && i < text.length) {
            when (text[i]) {
                '(' -> depth++
                ')' -> depth--
            }
            i++
        }
        return i
    }
}
