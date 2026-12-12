package io.github.xerootg.gemstone.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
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
 * for it. The header grows from one line of [style], so a word that wraps gives only its first
 * line: the whole block would make the header start as large as the lines together.
 */
fun Modifier.heroWord(word: HeroWord, style: TextStyle): Modifier = composed {
    val transition = LocalTransition.current
    val line = with(LocalDensity.current) { if (style.lineHeight.isSp) style.lineHeight.toPx() else 0f }
    onGloballyPositioned { word.rect = firstLine(it.rootRect(), line) }
        .graphicsLayer { alpha = if (transition.phase != Phase.Idle && transition.hiddenHeroKey == word.key) 0f else 1f }
}

/** The top line of a block of text laid out in [rect], each line [line] pixels tall. */
internal fun firstLine(rect: Rect, line: Float): Rect =
    if (line <= 0f || rect.height <= line) rect else rect.copy(bottom = rect.top + line)
