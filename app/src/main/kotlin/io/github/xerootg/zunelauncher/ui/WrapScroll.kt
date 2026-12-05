package io.github.xerootg.zunelauncher.ui

import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp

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
 * out; beyond it the lines before the last are kept and the last holds the whole rest, unwrapped.
 */
fun wrapThenScroll(text: String, lineEnds: List<Int>, maxLines: Int): WrapLines {
    require(maxLines >= 1) { "at least one line" }
    val starts = listOf(0) + lineEnds.dropLast(1)
    val laid = starts.zip(lineEnds) { from, to -> text.substring(from, to).trim() }
    if (laid.size <= maxLines) return WrapLines(laid.ifEmpty { listOf(text.trim()) }, scrolls = false)
    val kept = laid.take(maxLines - 1)
    val rest = text.substring(if (maxLines > 1) lineEnds[maxLines - 2] else 0).trim()
    return WrapLines(kept + rest, scrolls = true)
}

/** Lays [text] out in [style] across [width] and decides how it wraps and scrolls; see [wrapThenScroll]. */
@Composable
fun rememberWrapLines(text: String, style: TextStyle, width: Dp, maxLines: Int): WrapLines {
    val measurer = rememberTextMeasurer()
    val shown = style.onCanvas()
    val room = with(LocalDensity.current) { width.roundToPx() }
    return remember(text, shown, room, maxLines) {
        val layout = measurer.measure(text, shown, constraints = Constraints(maxWidth = room.coerceAtLeast(0)))
        val ends = (0 until layout.lineCount).map { layout.getLineEnd(it) }
        wrapThenScroll(text, ends, maxLines)
    }
}

/** How fast a scrolling line moves, in units a second, and the gap before it comes round again. */
private const val ScrollSpeed = 30f
private const val ScrollGap = 16f

/**
 * Draws [lines] in [style], the first baseline [firstBaseline] units below the top of its room
 * and each next one [pitch] units lower. A last line that does not fit scrolls sideways, round
 * and round, after a moment's pause. A screen reader hears the whole text once.
 */
@Composable
fun WrapScrollText(
    lines: WrapLines,
    style: TextStyle,
    color: Color,
    firstBaseline: Float,
    pitch: Float,
    modifier: Modifier = Modifier,
) {
    val whole = lines.lines.joinToString(" ")
    val drawn = style.copy(color = color)
    val speed = zuneUnits(ScrollSpeed)
    val gap = zuneUnits(ScrollGap)
    Box(modifier.clearAndSetSemantics { text = AnnotatedString(whole) }) {
        lines.lines.forEachIndexed { i, line ->
            val last = i == lines.lines.lastIndex
            val place = Modifier.baselineAt(firstBaseline + pitch * i)
            val move = if (last && lines.scrolls) {
                Modifier.basicMarquee(iterations = Int.MAX_VALUE, spacing = MarqueeSpacing(gap), velocity = speed)
            } else {
                Modifier
            }
            TypeText(line, drawn, place.then(move))
        }
    }
}
