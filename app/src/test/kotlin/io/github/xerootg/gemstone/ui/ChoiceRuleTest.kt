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
     * own colour stripe, a tile's fill, the letter under the finger on the index, a sheet's
     * turned-over palette and the hold button's filling line. Each place allowed is one
     * declaration, so a new use elsewhere in the same file is still caught.
     */
    @Test
    fun theAccentIsReadOnlyForLinesFillsAndThePressHighlight() {
        val allowed = setOf(
            "apps/AppsScreen.kt#AppsScreen", // the search box's cursor
            "ui/TextBox.kt#GemTextBox", // a box's cursor
            "calendar/CalendarViews.kt#stripeColour", // a calendar without a colour of its own
            "home/HomeScreen.kt#InitialTile", // a tile's fill behind its initial
            "ui/AlphabetScrubber.kt#AlphabetScrubber", // the letter under the finger
            "ui/Sheet.kt#SheetPanel", // a sheet's palette, turned over
            "ui/HoldSheet.kt#HoldButton", // the hold button's line filling while held
            "audiodev/MetroEqControl.kt#EqBandSlider", // equalizer slider fill bar
            "audiodev/MetroEqControl.kt#MetroRangeSlider", // range slider fill bar
            "phone/PhoneScreen.kt#HistorySection", // a missed call's mark beside its row
            "phone/PhoneScreen.kt#KeypadSection", // the call key's fill
            "phone/CallScreen.kt#OnCallScreen", // the end key's fill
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
            "clock/AlarmFormScreen.kt",
            "clock/ClockScreen.kt",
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
            "clock/AlarmFormScreen.kt",
            "messaging/AppPickerScreen.kt",
            "navigation/NavigationAppsScreen.kt",
            "settings/EarbudsPage.kt",
        )
        for (page in several) {
            val text = sources.getValue(page)
            assertTrue(page, Regex("""\bchecked\s*=""").containsMatchIn(text) && "onOffLine(" in text)
        }
        // Rows that keep a look of their own (a genre among the catalogue's, the song playing in the
        // queue, a settings row) dim by the same brightness.
        for (row in listOf("market/MarketRows.kt", "music/MusicRows.kt", "ui/Components.kt", "ui/SettingRow.kt")) assertTrue(row, "chosenAlpha" in sources.getValue(row))
    }

    /**
     * Pages mark a row of several at once through the row's `checked`, never [chosen] on their
     * own, so the name alone dims and a settings row keeps its state words first.
     */
    @Test
    fun rowsOfSeveralAreMarkedThroughTheRowsOwnParameter() {
        val rows = setOf("ui/Choice.kt", "ui/Components.kt", "ui/SettingRow.kt")
        val found = sources.filterKeys { it !in rows }.filterValues { "Modifier.chosen(" in it }.keys
        assertEquals(emptySet<String>(), found)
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
