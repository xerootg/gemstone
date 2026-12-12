package io.github.xerootg.gemstone.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.AlignmentLine
import io.github.xerootg.gemstone.motion.GemMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the giant header grows from when no word was tapped, and how its press lights it. */
class GiantHeaderTest {
    private val width = 1088f
    private val unit = width / 272f

    // A header at rest: 256 sp tall, its left edge off the screen, as the page header lays it out.
    private val rest = Rect(-35f * unit, -100f, 2000f, -100f + 256f * unit * 2f / 3f)

    @Test
    fun withNoTappedWordItGrowsFromAWordOneSixthOfItsDrawnSize() {
        val from = defaultHeaderOrigin(rest, width)
        // A 20-point word against the header's 128 points as drawn.
        assertEquals(rest.height * 40f / 256f, from.height, 0.01f)
    }

    @Test
    fun thatWordStandsAtTheLeftEdgeLowOnTheScreen() {
        val from = defaultHeaderOrigin(rest, width)
        assertEquals(0f, from.left, 0f)
        assertEquals(190f * unit, from.center.y, 0.01f)
    }

    @Test
    fun theOriginDoesNotDependOnWhereTheHeaderRestsDown() {
        val lower = rest.translate(0f, 300f)
        assertEquals(defaultHeaderOrigin(rest, width).center.y, defaultHeaderOrigin(lower, width).center.y, 0.01f)
    }

    @Test
    fun aPressLiftsTheHeaderFromItsOwnOpacityToFull() {
        assertEquals(0.4f, headerAlpha(0.4f, 0f), 0f)
        assertEquals(1f, headerAlpha(0.4f, 1f), 0f)
        assertEquals(0.7f, headerAlpha(0.4f, 0.5f), 0.0001f)
        // Returning, the press dims with the word's own fade under it.
        assertEquals(0.8f, headerAlpha(0.6f, 0.5f), 0.0001f)
    }

    @Test
    fun aPressNeverDrawsBeyondItsRange() {
        assertEquals(1f, headerAlpha(0.4f, 1.5f), 0f)
        assertEquals(0.4f, headerAlpha(0.4f, -1f), 0f)
    }

    @Test
    fun theHeaderLightsAfterAShortHoldAndDimsOverFifteenFrames() {
        assertEquals(GemMotion.frames(18), GemMotion.HeaderHold)
        assertEquals(15, GemMotion.HeaderSettle)
        // Sooner than a row lights, so the back press is seen before the page moves.
        assertTrue(GemMotion.HeaderHold < GemMotion.HoldSelect)
    }

    @Test
    fun aWrappedWordGivesOnlyItsFirstLine() {
        // Three lines, 30 apart, each with 6 below its baseline.
        val block = Rect(10f, 100f, 300f, 190f)
        assertEquals(Rect(10f, 100f, 300f, 130f), firstLine(block, 24, 84))
    }

    @Test
    fun aSingleLineIsKeptWhole() {
        // Taller than a 28-pixel line height would make it: kept whole all the same.
        val line = Rect(10f, 100f, 300f, 134f)
        assertEquals(line, firstLine(line, 27, 27))
        // Something with no baselines is kept as laid out.
        assertEquals(line, firstLine(line, AlignmentLine.Unspecified, AlignmentLine.Unspecified))
    }
}
