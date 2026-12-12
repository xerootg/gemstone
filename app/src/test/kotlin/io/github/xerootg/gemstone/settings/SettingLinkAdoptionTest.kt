package io.github.xerootg.gemstone.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every row on the settings pages that opens a page hands that page the place of its name, so
 * the page's header grows out of the tapped name: such rows are [SettingLink]s, and the pages
 * pass on an opener that keeps the place rather than one that drops it.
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

    /** The text of each SettingRow call's trailing lambda, found by matching its brackets. */
    private fun rowLambdas(source: String): List<String> {
        val found = mutableListOf<String>()
        var at = source.indexOf("SettingRow(")
        while (at >= 0) {
            var i = at + "SettingRow(".length
            var depth = 1
            while (depth > 0 && i < source.length) {
                when (source[i]) {
                    '(' -> depth++
                    ')' -> depth--
                }
                i++
            }
            val rest = source.substring(i).trimStart()
            if (rest.startsWith("{")) found += rest.take(120)
            at = source.indexOf("SettingRow(", i)
        }
        return found
    }

    @Test
    fun noSettingRowOpensAPageWithoutItsName() {
        // SettingLink itself is a SettingRow that opens with the name's place.
        val opening = Regex("""^\{\s*(on)?[oO]pen\((?!word\.origin\(\))""")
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

    // The functions of a shared file that only settings shows: their names end in "Settings".
    private fun settingsFunctions(text: String): List<String> =
        Regex("""fun (<[^>]*> )?\w+Settings\([^)]*\)""").findAll(text).map { it.value }.toList().also {
            assertTrue("no settings part found", it.isNotEmpty())
        }
}
