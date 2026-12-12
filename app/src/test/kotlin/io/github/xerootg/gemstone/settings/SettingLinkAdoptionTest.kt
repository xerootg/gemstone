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
 * another word, and a link named by a value opens a page headed by that same value.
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
            // Its own declaration is not a call.
            if (!source.substring(0, at).endsWith("fun ")) found += source.substring(start, end - 1) to source.substring(end).trimStart().take(120)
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

    /**
     * For each link named by a value rather than written out, what heads the page it opens: the
     * file that page is in and the text that heads it, which must name it by the same value. A
     * new link named by a value fails until it is added here, so its pairing is looked at.
     */
    private val valueNamed: Map<String, List<Pair<String, String>>> = mapOf(
        // A saved conversation link, web hook or command is headed by its own name once open.
        "link.name" to listOf("chats/ChatLinkScreens.kt" to "GemScreen(existing?.name ?: ADD)"),
        "ADD" to listOf("chats/ChatLinkScreens.kt" to "if (id == null) ADD", "chats/ChatLinkScreens.kt" to "existing?.name ?: ADD"),
        "hook.name" to listOf("automation/WebHookScreens.kt" to "GemScreen(existing?.name ?: "),
        "command.name" to listOf(
            "automation/CommandScreens.kt" to "existing?.name ?: \"add a tasker task\"",
            "automation/CommandScreens.kt" to "existing?.name ?: \"add an app shortcut\"",
            "automation/CommandScreens.kt" to "existing?.name ?: \"add a link\"",
        ),
        // Each kind's add row is named as its form, or the shortcut picker, is headed.
        "words.add" to listOf(
            "automation/CommandScreens.kt" to "Words(\"add a tasker task\"",
            "automation/CommandScreens.kt" to "Words(\"add an app shortcut\"",
            "automation/CommandScreens.kt" to "Words(\"add a link\"",
            "automation/CommandScreens.kt" to "GemScreen(\"add an app shortcut\")",
        ),
        // A server's account page is headed by the server's label.
        "account.label" to listOf("settings/AccountScreen.kt" to "GemScreen(existing?.label ?: AddServer"),
        "saved.label" to listOf("settings/AccountScreen.kt" to "GemScreen(existing?.label ?: AddServer"),
        "FeedSource.LABEL" to listOf("podcasts/FeedsScreen.kt" to "GemScreen(FeedSource.LABEL,"),
        // Checked against each page's title by the test of the settings list below.
        "entry.name" to emptyList(),
    )

    @Test
    fun aLinkNamedByAValueOpensAPageHeadedByThatValue() {
        val unknown = pages.flatMap { file ->
            linkCalls(file.readText())
                .filter { "title =" !in it && !it.trimStart().startsWith("\"") }
                .map { Regex("""^\s*([\w.?]+)\s*(,|$)""").find(it)?.groupValues?.get(1) ?: it.trim().take(40) }
                .filter { it !in valueNamed }
                .map { "${file.name}: $it" }
        }
        assertEquals(emptyList<String>(), unknown)
        for ((name, heads) in valueNamed) for ((path, head) in heads) {
            assertTrue("$name: $path is no longer headed by $head", head in root.resolve(path).readText())
        }
    }

    @Test
    fun theSettingsListNamesEachPageByItsHeaderWord() {
        for (entry in SettingsEntries.filterIsInstance<SettingsEntry.Opens>()) {
            val screen = entry.screen
            val title = when (screen) {
                is Screen.Setting -> screen.page.title
                Screen.NavigationApps -> "navigation apps"
                else -> "media sources"
            }
            assertEquals(title, entry.name)
        }
        assertTrue("media sources" in headerWords())
        assertTrue("navigation apps" in headerWords())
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
