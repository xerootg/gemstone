package io.github.xerootg.gemstone.ui

import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import io.github.xerootg.gemstone.motion.LocalAnimationsRemoved

/**
 * A long name laid out the way the launcher shows one: it wraps onto as many lines as it is
 * allowed, and what still does not fit stays on the last line, which then scrolls sideways to
 * show the rest. Nothing is ever cut with an ellipsis. [lines] are the lines to draw, top first;
 * [scrolls] says the last one is wider than its room.
 */
data class WrapLines(val lines: List<String>, val scrolls: Boolean)

/**
 * Decides [WrapLines] for [text] from where a layout of it with no line limit ended each line
 * ([lineEnds], offsets into [text], one per line). Within [maxLines] every line is kept as laid
 * out; beyond it the lines before the last are kept and the last holds the whole rest, unwrapped,
 * its hard line breaks turned to spaces so all of it can scroll into view on one line.
 */
fun wrapThenScroll(text: String, lineEnds: List<Int>, maxLines: Int): WrapLines {
    require(maxLines >= 1) { "at least one line" }
    val starts = listOf(0) + lineEnds.dropLast(1)
    val laid = starts.zip(lineEnds) { from, to -> text.substring(from, to).trim() }
    if (laid.size <= maxLines) return WrapLines(laid.ifEmpty { listOf(text.trim()) }, scrolls = false)
    val kept = laid.take(maxLines - 1)
    val rest = text.substring(if (maxLines > 1) lineEnds[maxLines - 2] else 0).trim().replace(LineBreaks, " ")
    return WrapLines(kept + rest, scrolls = true)
}

// A hard line break and the spaces around it, as one space on a scrolling line.
private val LineBreaks = Regex("""\s*[\r\n\u2028\u2029]+\s*""")

/**
 * Lays [text] out in [style] across [width] and decides how it wraps and scrolls; see
 * [wrapThenScroll]. The first line alone may be held to a narrower [firstWidth], to keep it clear
 * of something beside it, and the rest then wraps across [width]. It measures the way drawn text
 * lays out ([rememberCanvasMeasurer]), so the decision matches what is drawn.
 */
@Composable
fun rememberWrapLines(text: String, style: TextStyle, width: Dp, maxLines: Int, firstWidth: Dp = width): WrapLines {
    val density = LocalDensity.current
    val measurer = rememberCanvasMeasurer()
    val shown = style.onCanvas()
    val room = with(density) { width.roundToPx() }
    val firstRoom = with(density) { firstWidth.roundToPx() }
    return remember(measurer, text, shown, room, firstRoom, maxLines) {
        fun ends(from: Int, across: Int): List<Int> {
            val layout = measurer.measure(text.substring(from), shown, constraints = Constraints(maxWidth = across.coerceAtLeast(0)))
            return (0 until layout.lineCount).map { from + layout.getLineEnd(it) }
        }
        val first = ends(0, firstRoom)
        val all = if (firstRoom == room || first.size < 2) first else listOf(first[0]) + ends(first[0], room)
        wrapThenScroll(text, all, maxLines)
    }
}

/**
 * A text measurer that lays text out as drawn text lays out: at the stock density from the
 * provided numbers, for a style that went through [onCanvas], so what it measures matches what is
 * drawn whatever the font scale.
 */
@Composable
internal fun rememberCanvasMeasurer(): TextMeasurer {
    val resolver = LocalFontFamilyResolver.current
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    return remember(resolver, density.density, density.fontScale, direction) {
        TextMeasurer(resolver, Density(density.density, density.fontScale), direction)
    }
}

/**
 * How fast a scrolling line moves, in units a second, the gap before it comes round again, and
 * how many times it goes round before it rests at its start, so a page left open does not
 * redraw every frame for as long as it is on screen.
 */
private const val ScrollSpeed = 30f
private const val ScrollGap = 16f
private const val ScrollRounds = 3

/**
 * Draws [lines] in [style], the first baseline [firstBaseline] units below the top of its room
 * and each next one [pitch] units lower. A last line that does not fit scrolls sideways a few
 * times round, after a moment's pause, then rests at its start; with the system's animations
 * removed it does not move at all. A screen reader hears [whole], the text as written, once,
 * so a word broken across lines is still read as one word. [glow] lights every line as a pressed
 * row's name lights. [firstLine] is the first drawn line's own, for whatever needs where that line
 * alone sits rather than the whole block.
 */
@Composable
fun WrapScrollText(
    lines: WrapLines,
    whole: String,
    style: TextStyle,
    color: Color,
    firstBaseline: Float,
    pitch: Float,
    modifier: Modifier = Modifier,
    glow: (() -> Float)? = null,
    firstLine: Modifier = Modifier,
) {
    val speed = gemUnits(ScrollSpeed)
    val gap = gemUnits(ScrollGap)
    // The marquee runs on its own clock, which the system's animation setting does not slow.
    val still = LocalAnimationsRemoved.current
    Box(modifier.clearAndSetSemantics { text = AnnotatedString(whole) }) {
        lines.lines.forEachIndexed { i, line ->
            val last = i == lines.lines.lastIndex
            val place = Modifier.baselineAt(firstBaseline + pitch * i).then(if (i == 0) firstLine else Modifier)
            val move = if (last && lines.scrolls && !still) {
                Modifier.basicMarquee(iterations = ScrollRounds, spacing = MarqueeSpacing(gap), velocity = speed)
            } else {
                Modifier
            }
            RowText(line, style, color, place.then(move), glow = glow)
        }
    }
}
