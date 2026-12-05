package io.github.xerootg.zunelauncher.ui

import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class GlyphTest {
    private fun segments(outline: GlyphOutline) = outline.indices.map { outline[it] to outline[(it + 1) % outline.size] }

    private fun cross(o: GlyphPoint, a: GlyphPoint, b: GlyphPoint) = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)

    /** Whether segments a..b and c..d cross at a point inside both (touching at an end does not count). */
    private fun crosses(a: GlyphPoint, b: GlyphPoint, c: GlyphPoint, d: GlyphPoint): Boolean {
        val d1 = cross(c, d, a)
        val d2 = cross(c, d, b)
        val d3 = cross(a, b, c)
        val d4 = cross(a, b, d)
        val eps = 1e-6f
        return ((d1 > eps && d2 < -eps) || (d1 < -eps && d2 > eps)) && ((d3 > eps && d4 < -eps) || (d3 < -eps && d4 > eps))
    }

    private fun distance(p: GlyphPoint, a: GlyphPoint, b: GlyphPoint): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0f) 0f else (((p.x - a.x) * dx + (p.y - a.y) * dy) / len2).coerceIn(0f, 1f)
        val x = a.x + t * dx - p.x
        val y = a.y + t * dy - p.y
        return sqrt(x * x + y * y)
    }

    @Test
    fun noOutlineCrossesItself() {
        for (icon in ZuneIcon.entries) {
            Glyphs.of(icon).outlines.forEachIndexed { n, outline ->
                assertTrue("$icon outline $n has too few points", outline.size >= 3)
                val segs = segments(outline)
                for (i in segs.indices) for (j in i + 2 until segs.size) {
                    // The first and last segments meet where the outline closes.
                    if (i == 0 && j == segs.lastIndex) continue
                    if (crosses(segs[i].first, segs[i].second, segs[j].first, segs[j].second)) {
                        fail("$icon outline $n crosses itself between ${segs[i].first} and ${segs[j].first}")
                    }
                }
            }
        }
    }

    @Test
    fun outlinesNeitherCrossNorTouchOneAnother() {
        for (icon in ZuneIcon.entries) {
            val outlines = Glyphs.of(icon).outlines
            for (a in outlines.indices) for (b in a + 1 until outlines.size) {
                for ((p, q) in segments(outlines[a])) for ((r, s) in segments(outlines[b])) {
                    assertTrue("$icon outlines $a and $b cross", !crosses(p, q, r, s))
                }
                // Kept apart by a clear gap, so no two parts read as one blot.
                val gap = minOf(
                    outlines[a].minOf { p -> segments(outlines[b]).minOf { (r, s) -> distance(p, r, s) } },
                    outlines[b].minOf { p -> segments(outlines[a]).minOf { (r, s) -> distance(p, r, s) } },
                )
                assertTrue("$icon outlines $a and $b are only $gap apart", gap >= 0.1f)
            }
        }
    }

    @Test
    fun linesKeepTheirThickness() {
        // A ring's outer and inner outline, and the edges of every band, stay a line's width apart.
        val ring = Glyphs.of(ZuneIcon.Heart).outlines
        assertTrue(ring.size == 2)
        val gap = ring[1].minOf { p -> segments(ring[0]).minOf { (r, s) -> distance(p, r, s) } }
        assertTrue("the heart's outline is $gap thick", abs(gap - 2f * Glyphs.Half) < 0.02f)
    }

    @Test
    fun glyphsStayInsideTheirRing() {
        // The ring's inside edge is about 1.87 glyph units out on the smallest buttons.
        for (icon in ZuneIcon.entries) {
            for (outline in Glyphs.of(icon).outlines) for (p in outline) {
                assertTrue("$icon reaches $p", sqrt(p.x * p.x + p.y * p.y) < 1.8f)
            }
        }
    }

    @Test
    fun anArrowIsOneOutlineWithItsShaft() {
        assertTrue(Glyphs.of(ZuneIcon.Back).outlines.size == 1)
        assertTrue(Glyphs.of(ZuneIcon.Repeat).outlines.size == 1)
        // Shuffle: the over strand with its head, and the under strand in two pieces.
        assertTrue(Glyphs.of(ZuneIcon.Shuffle).outlines.size == 3)
    }
}
