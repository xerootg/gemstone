package io.github.xerootg.gemstone.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.onGloballyPositioned
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.motion.LocalTransition
import io.github.xerootg.gemstone.motion.Phase

/**
 * A word that grows into the next page's giant header when tapped: where it was last laid out,
 * and its [key], which the navigator hands back so the word stays hidden while the header stands
 * in for it. Not state, so following the word's place never recomposes anything.
 */
class HeroWord(val key: String) {
    internal var rect: Rect? = null

    /** What to push with the page the word opens. */
    fun origin(): HeroOrigin = HeroOrigin(key, rect)
}

@Composable
fun rememberHeroWord(key: String): HeroWord = remember(key) { HeroWord(key) }

/**
 * Follows where [word] is, for the header to grow from, and hides it while the header stands in
 * for it. The header grows from one line, so a word that wraps gives only its first line: the
 * whole block would make the header start as large as the lines together. The line is read from
 * the text as laid out, by its first and last baselines, never worked out from a style: a single
 * line's box can be taller than the style's line height (its top and foot are the face's own),
 * and cutting it to that height would start the header smaller and higher than the word.
 */
fun Modifier.heroWord(word: HeroWord): Modifier = composed {
    val transition = LocalTransition.current
    onGloballyPositioned { word.rect = firstLine(it.rootRect(), it[FirstBaseline], it[LastBaseline]) }
        .graphicsLayer { alpha = if (transition.phase != Phase.Idle && transition.hiddenHeroKey == word.key) 0f else 1f }
}

/**
 * The top line of a block of text laid out in [rect], whose first and last baselines are [first]
 * and [last] pixels below its top. One line, or no baselines at all, keeps the whole block; more
 * than one runs from the top to as far below the first baseline as the block runs below its last.
 */
internal fun firstLine(rect: Rect, first: Int, last: Int): Rect {
    if (first == AlignmentLine.Unspecified || last == AlignmentLine.Unspecified || last <= first) return rect
    val below = rect.height - last
    return rect.copy(bottom = (rect.top + first + below).coerceAtMost(rect.bottom))
}
