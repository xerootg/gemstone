package io.github.xerootg.zunelauncher.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints

/**
 * Where content [content] pixels tall starts in a room [room] pixels tall, to rest on the room's
 * foot: never above the room's top, so content taller than the room starts there (and scrolls),
 * and at the top too when the room has no foot ([Constraints.Infinity]).
 */
fun footTop(room: Int, content: Int): Int = if (room == Constraints.Infinity) 0 else (room - content).coerceAtLeast(0)

/**
 * Takes all the height it is given and stands its content on the foot of it, so a short stack
 * of entries rests on the bottom edge however tall the screen, and moves up as the room shrinks
 * (a keyboard coming up) until it reaches the top. Content taller than the room is held to it,
 * so a scrolling column inside scrolls. Given no limit to its height, it is as tall as its
 * content and stands it at the top.
 */
fun Modifier.restOnFoot(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minHeight = 0))
    val height = if (constraints.hasBoundedHeight) constraints.maxHeight else placeable.height
    layout(placeable.width, height) { placeable.place(0, footTop(height, placeable.height)) }
}
