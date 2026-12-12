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
        // A spacer or empty box item standing in for the frame's gap.
        val gap = Regex("""item \{ (Spacer|Box)\(Modifier\.height\(gemUnits\((16f|ListLead|ListGap|SettingsLead)\)\)\) \}""")
        assertEquals(emptyList<String>(), found(gap))
        assertEquals(emptyList<String>(), found(Regex("""\bListGap\b""")))
    }

    @Test
    fun aListThatWaitsIsOneListThroughTheWait() {
        // A wait in a list of its own mounts a fresh list when the rows come, so they never fade in.
        // The automation page waits before its twist is built, and a link's form for the link to
        // edit: neither is a list whose rows arrive.
        val early = Regex("""return\S* (GemScreen\(\w+\) \{ )?(GemList|GemGrid|PictureGrid)\((0, line = null, )?loading = true""")
        assertEquals(emptyList<String>(), found(early, setOf("ui/GemList.kt", "automation/AutomationScreen.kt", "chats/ChatLinkScreens.kt")))
        // Nor does a catalogue's shelf put out a loading line of its own inside the list.
        assertEquals(emptyList<String>(), found(Regex("""parts \?: return item""")))
    }

    @Test
    fun aListThatHoldsATextBoxIsAForm() {
        val boxes = Regex("""\bGemTextBox\(""")
        // The arguments may run over several lines, up to the list's content.
        val forms = Regex("""\b(GemList|SectionList|IdentityPage)\([^{]*?\bform = true|\bForm \{""")
        // The confirmation sheet's code box stands alone on its sheet, with nothing to tap or
        // scroll around it; the other two are where text boxes and forms are made.
        val outside = setOf("ui/HoldSheet.kt", "ui/TextBox.kt", "ui/GemList.kt")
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

    @Test
    fun noSectionWaitsOutsideItsList() {
        // A section that puts out a loading line of its own in place of its list never fades its
        // rows in, and loses the frame's start and room; it waits inside the list instead.
        assertEquals(emptyList<String>(), found(Regex("""return Status\("loading"""")))
    }

}
