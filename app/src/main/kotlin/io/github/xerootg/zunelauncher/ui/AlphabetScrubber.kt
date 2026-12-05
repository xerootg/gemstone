package io.github.xerootg.zunelauncher.ui

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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

const val IndexLetters = "#ABCDEFGHIJKLMNOPQRSTUVWXYZ"

/** The letter a name files under; everything that is not a letter goes under '#'. */
fun groupLetter(name: String): String {
    val first = name.trim().firstOrNull() ?: return "#"
    return if (first.isLetter()) first.uppercaseChar().toString() else "#"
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
fun scrubberWidth(): Dp = zuneUnits(14f)

/**
 * How wide the index takes touches: wider than its letters, as a finger is, and never narrower
 * than a finger on a narrow phone. The extra reaches over the list's right edge, where rows hold
 * nothing; it is set apart from [scrubberWidth], so slimming the letters' column costs no reach.
 */
@Composable
private fun scrubberTouchWidth(): Dp = maxOf(zuneUnits(ScrubberTouch), 32.dp)

/** How wide the index takes touches, in units, before the narrow-phone floor. */
private const val ScrubberTouch = 24f

/** The index's letters: the ramp's small size, semibold so they hold up at it, set solid so all 27 fit a short list. */
private val IndexLetter = ZuneType.Sub.copy(fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, lineHeight = ZuneType.Sub.fontSize)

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
    val inset = zuneUnits(3f)
    Box(modifier.fillMaxHeight()) {
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(scrubberTouchWidth())
                // Inside the padding, so a touch's share of the height is exactly its letter's cell.
                .padding(vertical = inset)
                .pointerInput(Unit) {
                    fun pick(y: Float) {
                        // The marker is placed in the whole index, past the inset.
                        fingerY = y + inset.toPx()
                        val index = (y / size.height * IndexLetters.length).toInt().coerceIn(0, IndexLetters.lastIndex)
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
                },
            horizontalAlignment = Alignment.End,
        ) {
            // Each letter in the middle of an equal share of the height, the same share a touch
            // resolves to, so the letters never run out of room or drift from their touches.
            for (char in IndexLetters) {
                val letter = char.toString()
                Box(Modifier.weight(1f).width(scrubberWidth()), contentAlignment = Alignment.Center) {
                    ZuneText(
                        letter,
                        IndexLetter,
                        color = when {
                            letter == active -> palette.accent
                            letter in present -> palette.text
                            else -> palette.faint
                        },
                    )
                }
            }
        }
        active?.let { letter ->
            // The same marker as the list's, so it is no larger than the one it points at.
            val slot = zuneUnits(MarkerShape.Row.slotHeight)
            val markerLeft = zuneUnits(34f)
            LetterMarker(
                letter,
                MarkerShape.Row,
                backed = true,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(-markerLeft.roundToPx(), (fingerY - slot.toPx() / 2).toInt().coerceAtLeast(0)) },
            )
        }
    }
}
