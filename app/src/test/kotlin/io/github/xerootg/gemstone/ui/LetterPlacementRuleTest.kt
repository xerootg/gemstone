package io.github.xerootg.gemstone.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Keeps every text on the two routes that place its letters to a fraction of a pixel
 * ([unrounded]): [onCanvas] for drawn and measured text, [forField] for a field. A text laid out
 * off them would have its letters' widths rounded to whole pixels again, and one measured off
 * them would no longer be measured as it is drawn.
 */
class LetterPlacementRuleTest {
    private val root = File("src/main/kotlin/io/github/xerootg/gemstone")

    /** Every source file by its path under the package, with its text. */
    private val sources: Map<String, String> = root.walkTopDown()
        .filter { it.isFile && it.extension == "kt" }
        .associate { it.relativeTo(root).invariantSeparatorsPath to it.readText() }

    /** The text of the function declared by [signature] in [source], up to the next blank line. */
    private fun body(source: String, signature: String): String {
        val from = source.indexOf(signature)
        assertTrue("$signature is declared", from >= 0)
        return source.substring(from).substringBefore("\n\n")
    }

    @Test
    fun bothRoutesPlaceLettersToAFractionOfAPixel() {
        val type = sources.getValue("ui/Type.kt")
        assertTrue(".unrounded()" in body(type, "fun TextStyle.onCanvas(): TextStyle"))
        assertTrue(".unrounded()" in body(type, "fun TextStyle.forField(): TextStyle"))
    }

    @Test
    fun everyFileThatLaysTextOutTakesOneOfTheRoutes() {
        val laysOut = Regex("""\b(BasicText|BasicTextField|TextMeasurer)\(|\brememberCanvasMeasurer\(\)|\brememberTextMeasurer\(""")
        val route = Regex("""\.(onCanvas|forField)\(\)""")
        val off = sources.filter { (_, text) -> laysOut.containsMatchIn(text) && !route.containsMatchIn(text) }.keys.sorted()
        assertEquals(emptyList<String>(), off)
    }

    @Test
    fun theSourcesAreFound() {
        assertTrue(sources.size > 100)
        assertTrue(sources.count { (_, text) -> "BasicText(" in text } > 5)
    }
}
