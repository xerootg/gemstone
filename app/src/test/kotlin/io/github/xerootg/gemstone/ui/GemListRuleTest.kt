package io.github.xerootg.gemstone.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Keeps every scrolling list in the list frame: no screen builds a lazy list of its own, pads one
 * for the navigation bar alone, adds its own gap at the top or room at the foot, or decides for
 * itself how a form treats the keyboard.
 */
class GemListRuleTest {
    private val root = File("src/main/kotlin/io/github/xerootg/gemstone")

    private val sources: Map<String, String> = root.walkTopDown()
        .filter { it.isFile && it.extension == "kt" }
        .associate { it.relativeTo(root).invariantSeparatorsPath to it.readText() }

    private fun found(pattern: Regex, except: Set<String> = setOf("ui/GemList.kt")): List<String> =
        sources.filterKeys { it !in except }.flatMap { (path, text) -> pattern.findAll(text).map { "$path: ${it.value}" } }

    @Test
    fun theSourcesAreFound() {
        assertTrue(sources.size > 100)
        assertTrue("ui/GemList.kt" in sources)
    }

    @Test
    fun everyVerticalListIsAGemListOrAGemGrid() {
        assertEquals(emptyList<String>(), found(Regex("""\b(LazyColumn|LazyVerticalGrid)\(""")))
    }

    @Test
    fun noListPadsForTheNavigationBarAlone() {
        assertEquals(emptyList<String>(), found(Regex("""contentPadding = WindowInsets\.navigationBars""")))
    }

    @Test
    fun noScreenAddsItsOwnRunOutAtTheFoot() {
        assertEquals(emptyList<String>(), found(Regex("""listFoot\(\) \+ gemUnits\(RunOut\)""")))
    }

    @Test
    fun noListAddsItsOwnGapAtTheTop() {
        // A list's first item padded down, or a spacer item standing in for the frame's gap.
        assertEquals(emptyList<String>(), found(Regex("""item \{ Spacer\(Modifier\.height\(gemUnits\((16f|ListLead|ListGap|SettingsLead)\)\)\) \}""")))
        assertEquals(emptyList<String>(), found(Regex("""\bListGap\b""")))
    }

    @Test
    fun aListThatHoldsATextBoxIsAForm() {
        val boxes = Regex("""\bGemTextBox\(""")
        val forms = Regex("""\b(GemList|SectionList)\([^{\n]*form = true""")
        // Screens whose text box stands outside any list: the marketplace's search over its
        // entries, and the confirmation sheet's code.
        val outside = setOf("market/MarketScreen.kt", "ui/HoldSheet.kt", "ui/TextBox.kt", "ui/GemList.kt")
        val missing = sources.filter { (path, text) ->
            path !in outside && boxes.containsMatchIn(text) && !forms.containsMatchIn(text)
        }.keys
        assertEquals(emptySet<String>(), missing)
    }

    @Test
    fun formsTakeTheKeyboardThroughTheFrameAlone() {
        // The frame keeps a form clear of the keyboard; a list of its own doing so is gone.
        val own = Regex("""Modifier\.fillMaxSize\(\)\.imePadding\(\)\.scrollBar""")
        assertEquals(emptyList<String>(), found(own))
    }
}
