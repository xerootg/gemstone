package io.github.xerootg.gemstone.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Keeps every screen on one rule for chosen state and emphasis: brightness marks what is chosen,
 * one value of several is picked through a [ChoiceGroup], several at once through [chosen], and
 * the accent stays off the words of lists.
 */
class ChoiceRuleTest {
    private val root = File("src/main/kotlin/io/github/xerootg/gemstone")

    /** Every source file by its path under the package, with its text. */
    private val sources: Map<String, String> = root.walkTopDown()
        .filter { it.isFile && it.extension == "kt" }
        .associate { it.relativeTo(root).invariantSeparatorsPath to it.readText() }

    @Test
    fun theSourcesAreFound() {
        assertTrue(sources.size > 100)
        assertTrue("ui/Choice.kt" in sources)
    }

    /**
     * The accent is read only for marks that are not a list's words: a text cursor, a calendar's
     * own colour mark, a tile's fill, the letter under the finger on the index, and the hold
     * sheet's filling control and turned-over palette. Each place allowed is one declaration, so a
     * new use elsewhere in the same file is still caught.
     */
    @Test
    fun theAccentIsReadOnlyForLinesFillsAndThePressHighlight() {
        val allowed = setOf(
            "apps/AppsScreen.kt#AppsScreen", // the search box's cursor
            "ui/TextBox.kt#GemTextBox", // a box's cursor
            "calendar/CalendarViews.kt#ColourMark", // a calendar without a colour of its own
            "home/HomeScreen.kt#InitialTile", // a tile's fill behind its initial
            "ui/AlphabetScrubber.kt#AlphabetScrubber", // the letter under the finger
            "ui/HoldSheet.kt#GemHoldSheet", // the panel's palette, turned over
            "ui/HoldSheet.kt#HoldControl", // the control filling while held
        )
        val read = Regex("""\b(?:palette|LocalPalette\.current|outer)\.accent\b""")
        val found = sources.flatMap { (path, text) ->
            read.findAll(text).map { "$path#${declarationAt(text, it.range.first)}" }.filter { it !in allowed }
        }.toSet()
        assertEquals(emptySet<String>(), found)
    }

    /** No row or title takes a colour of its own, a check box or a menu title in the accent. */
    @Test
    fun noRowTitleOrMenuTitleCanTakeTheAccent() {
        val gone = Regex("""\btitleColor\b|\baccentOnText\b|\bcheckbox\s*=|\bhighlight\s*=\s*(?:index|at)\b""")
        val found = sources.flatMap { (path, text) -> gone.findAll(text).map { "$path: ${it.value}" } }
        assertEquals(emptyList<String>(), found)
    }

    /** A settings row is marked as one choice of several only by the group that holds its neighbours. */
    @Test
    fun oneValueOfSeveralIsPickedThroughAChoiceGroup() {
        val found = sources.filterKeys { it != "ui/Choice.kt" }.flatMap { (path, text) ->
            calls(text, "SettingRow").filter { Regex("""\bselected\s*=""").containsMatchIn(it) }.map { "$path: $it" }
        }
        assertEquals(emptyList<String>(), found)
    }

    /** Every picker adopted the system: the either-or values and lists of choices through a group, the pickers of several through [chosen]. */
    @Test
    fun everyPickerUsesTheSystem() {
        val groups = listOf(
            "automation/ActionRows.kt",
            "automation/WebHookScreens.kt",
            "calendar/TodoViews.kt",
            "email/MailAccountForm.kt",
            "settings/AccountScreen.kt",
            "settings/EarbudsPage.kt",
            "settings/SettingPageScreen.kt",
            "settings/VikunjaPage.kt",
            "settings/YtMusicPage.kt",
        )
        for (page in groups) assertTrue(page, "ChoiceGroup(" in sources.getValue(page))
        val several = listOf(
            "automation/HaSections.kt",
            "messaging/AppPickerScreen.kt",
            "navigation/NavigationAppsScreen.kt",
        )
        for (page in several) {
            val text = sources.getValue(page)
            assertTrue(page, "Modifier.chosen(" in text && "onOffLine(" in text)
        }
        // A settings row of several at once says so through its own parameter, which keeps the
        // state words first for a screen reader.
        val earbuds = sources.getValue("settings/EarbudsPage.kt")
        assertTrue(Regex("""\bchecked\s*=""").containsMatchIn(earbuds) && "onOffLine(" in earbuds)
        // Rows that keep a look of their own (a genre among the catalogue's, the song playing in the
        // queue, a settings row) dim by the same brightness.
        for (row in listOf("market/MarketRows.kt", "music/MusicRows.kt", "ui/SettingRow.kt")) assertTrue(row, "chosenAlpha" in sources.getValue(row))
    }

    /** A settings row takes [chosen] through its `checked`, so its state words are not lost. */
    @Test
    fun aSettingsRowIsMarkedThroughItsOwnParameter() {
        val found = sources.filterKeys { it != "ui/SettingRow.kt" }.flatMap { (path, text) ->
            calls(text, "SettingRow").filter { "Modifier.chosen(" in it }.map { "$path: $it" }
        }
        assertEquals(emptyList<String>(), found)
    }

    /**
     * No row is heard as a switch: an either-or value is two rows of a [ChoiceGroup], and one of
     * several at once is a check box through [chosen]. A row flipping its own name in place is
     * what this keeps from coming back.
     */
    @Test
    fun noRowIsASwitch() {
        val found = sources.flatMap { (path, text) -> Regex("""\bRole\.Switch\b""").findAll(text).map { "$path: ${it.value}" } }
        assertEquals(emptyList<String>(), found)
    }

    /** The name of the top-level function or value whose text holds [index] in [text]. */
    private fun declarationAt(text: String, index: Int): String? =
        Regex("""^(?:(?:private|internal|public|inline|const)\s+)*(?:fun\s+(?:<[^>]*>\s*)?(?:[\w.]+\.)?(\w+)\s*\(|val\s+(\w+)\b)""", RegexOption.MULTILINE)
            .findAll(text.substring(0, index)).lastOrNull()?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }

    /** The argument lists of every call to [name] in [text], parentheses balanced. */
    private fun calls(text: String, name: String): List<String> = Regex("""\b$name\(""").findAll(text).map { match ->
        var depth = 0
        var end = match.range.last
        while (end < text.length) {
            when (text[end]) {
                '(' -> depth++
                ')' -> if (--depth == 0) break
            }
            end++
        }
        text.substring(match.range.last + 1, end)
    }.toList()
}
