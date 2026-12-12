package io.github.xerootg.gemstone.ui

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import java.text.Normalizer
import kotlin.math.ceil

const val IndexLetters = "#ABCDEFGHIJKLMNOPQRSTUVWXYZ"

/**
 * The letter a name files under, always one the index can reach. An accented letter files under
 * its plain one ("Émile" under E); anything else that is not A to Z (digits, symbols, letters of
 * other alphabets) goes under '#'.
 */
fun groupLetter(name: String): String {
    val first = name.trim().firstOrNull() ?: return "#"
    val plain = Normalizer.normalize(first.toString(), Normalizer.Form.NFD).first().uppercaseChar()
    return if (plain in 'A'..'Z') plain.toString() else "#"
}

/**
 * The letter a touch at [letter] resolves to among [present]: itself, else the next one that
 * has entries, else the one before. Null when nothing is present.
 */
fun nearestLetter(letter: String, present: Set<String>): String? {
    val index = IndexLetters.indexOf(letter).coerceAtLeast(0)
    return (index..IndexLetters.lastIndex).map { IndexLetters[it].toString() }.firstOrNull { it in present }
        ?: (index downTo 0).map { IndexLetters[it].toString() }.firstOrNull { it in present }
}

/**
 * How wide the index is; lists leave this much room at their right edge for it. Just the width
 * its letters need, so names in the rows beside it keep as much of the screen as they can.
 */
@Composable
fun scrubberWidth(): Dp = gemUnits(14f)

/**
 * How wide the index takes touches: wider than its letters, as a finger is, and never narrower
 * than a finger on a narrow phone. The extra reaches over the list's right edge, where rows hold
 * nothing; it is set apart from [scrubberWidth], so slimming the letters' column costs no reach.
 */
@Composable
private fun scrubberTouchWidth(): Dp = maxOf(gemUnits(ScrubberTouch), 32.dp)

/** How wide the index takes touches, in units, before the narrow-phone floor. */
private const val ScrubberTouch = 24f

/** The index's letters: semibold so they hold up small, set solid so a letter is exactly as tall as its size. */
private val IndexLetter = GemType.Sub.copy(fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, lineHeight = GemType.Sub.fontSize)

/**
 * How the index's 27 letters fit the height it is given, in canvas units. Every letter keeps an
 * equal share of the height, the share a touch there resolves to; what changes with the height is
 * how large the letters are drawn and, on a very short list, how many of them.
 */
object IndexFit {
    /** The smallest a letter is drawn, in units; below it a letter cannot be read. */
    const val FloorUnits = 5f

    /** Each letter's share of an index [height] tall whose letters stand [inset] in from its top and foot. */
    fun cell(height: Float, inset: Float): Float = ((height - 2f * inset) / IndexLetters.length).coerceAtLeast(0f)

    /**
     * Every how many letters one is drawn, for shares [cell] tall: every letter while a share holds
     * a readable one, else as few as leave each drawn letter the room of that many shares, its
     * undrawn neighbours lending theirs.
     */
    fun step(cell: Float): Int =
        if (cell <= 0f) IndexLetters.length else ceil(FloorUnits / cell).toInt().coerceIn(1, IndexLetters.length)

    /** The size, in sp, a drawn letter takes for shares [cell] tall: the room [step] gives it, never above [fullSp]. */
    fun letterSp(cell: Float, fullSp: Float): Float = minOf(fullSp, cell * step(cell) / TypeRule.UnitsPerSp)

    /** Whether the letter at [index] is drawn for shares [cell] tall: the first always is, unless there is no room at all. */
    fun drawn(index: Int, cell: Float): Boolean = cell > 0f && index % step(cell) == 0

    /**
     * Which letter a touch [y] down an index [height] tall picks, its letters standing [inset] in
     * from its top and foot; a touch in the inset picks the first or last letter. Any one unit.
     */
    fun letterAt(y: Float, height: Float, inset: Float): Int {
        val span = height - 2f * inset
        if (span <= 0f) return 0
        return ((y - inset) / span * IndexLetters.length).toInt().coerceIn(0, IndexLetters.lastIndex)
    }
}

/**
 * The index down the right edge of a list. Touch it and drag: the list follows the letter
 * under the finger, and a marker beside the finger shows which letter that is. Letters with
 * nothing filed under them are dimmed and resolve to the next one that has something.
 */
@Composable
fun AlphabetScrubber(present: Set<String>, modifier: Modifier = Modifier, onLetter: (String) -> Unit) {
    val palette = LocalPalette.current
    val haptics = LocalHapticFeedback.current
    val currentPresent by rememberUpdatedState(present)
    val currentOnLetter by rememberUpdatedState(onLetter)
    var active by remember { mutableStateOf<String?>(null) }
    var fingerY by remember { mutableFloatStateOf(0f) }

    // The letters' column stands this far in from the index's top and foot.
    val inset = gemUnits(3f)
    BoxWithConstraints(modifier.fillMaxHeight()) {
        // The letters are sized to their share of the height, so all 27 shares show a letter
        // over the touch it stands for, however short the list.
        val unit = gemUnits(1f)
        val cell = IndexFit.cell(if (constraints.hasBoundedHeight) maxHeight / unit else Float.POSITIVE_INFINITY, inset / unit)
        val letterSize = IndexFit.letterSp(cell, GemType.Sub.fontSize.value).sp
        val style = IndexLetter.copy(fontSize = letterSize, lineHeight = letterSize)
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(scrubberTouchWidth())
                // Outside the padding, so a touch on the index's very top or foot still picks the
                // first or last letter; the inset is taken off inside, so a touch's share of the
                // height is exactly its letter's cell.
                .pointerInput(Unit) {
                    fun pick(y: Float) {
                        fingerY = y
                        val index = IndexFit.letterAt(y, size.height.toFloat(), inset.toPx())
                        val letter = nearestLetter(IndexLetters[index].toString(), currentPresent) ?: return
                        if (letter != active) {
                            active = letter
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            currentOnLetter(letter)
                        }
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        pick(down.position.y)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            if (change.positionChange().y != 0f) pick(change.position.y)
                            change.consume()
                        }
                        active = null
                    }
                }
                .padding(vertical = inset),
            horizontalAlignment = Alignment.End,
        ) {
            // Each letter in the middle of an equal share of the height, the same share a touch
            // resolves to, so the letters never drift from their touches. A letter drawn larger
            // than its share, on a list too short for all 27, reaches into its undrawn neighbours'.
            IndexLetters.forEachIndexed { index, char ->
                val letter = char.toString()
                Box(Modifier.weight(1f).width(scrubberWidth()), contentAlignment = Alignment.Center) {
                    if (IndexFit.drawn(index, cell)) {
                        GemText(
                            letter,
                            style,
                            Modifier.wrapContentHeight(unbounded = true),
                            color = when {
                                letter == active -> palette.accent
                                letter in present -> palette.text
                                else -> palette.faint
                            },
                        )
                    }
                }
            }
        }
        active?.let { letter ->
            // The same marker as the list's, so it is no larger than the one it points at.
            val slot = gemUnits(MarkerShape.Row.slotHeight)
            val markerLeft = gemUnits(34f)
            LetterMarker(
                letter,
                MarkerShape.Row,
                backed = true,
                silent = true,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(-markerLeft.roundToPx(), (fingerY - slot.toPx() / 2).toInt().coerceAtLeast(0)) },
            )
        }
    }
}
