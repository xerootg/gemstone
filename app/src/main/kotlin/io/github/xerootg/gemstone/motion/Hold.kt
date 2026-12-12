package io.github.xerootg.gemstone.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import kotlinx.coroutines.delay

/** How lit a held row is: 0 untouched, 1 selected. Read it while drawing so rows do not recompose. */
class HoldState {
    internal val source = MutableInteractionSource()
    internal val glow = Animatable(0f)
    val level: Float get() = glow.value
}

/**
 * The response of library rows to a finger. Nothing changes at the first touch, so scrolling
 * past a row does not flash it; held for a moment the row lights up as selected, and held
 * longer it opens its menu. On release it settles back over [settle] frames, eight for rows;
 * at zero it goes out at once, as letter markers do. [select] is how long the first stage
 * waits; rows of people and messages answer sooner than library rows.
 */
@Composable
fun rememberHold(select: Int = GemMotion.HoldSelect, settle: Int = 8): HoldState {
    val state = remember { HoldState() }
    val pressed by state.source.collectIsPressedAsState()
    LaunchedEffect(pressed) {
        if (pressed) {
            delay(select.toLong())
            state.glow.snapTo(1f)
        } else if (settle == 0) {
            state.glow.snapTo(0f)
        } else {
            state.glow.animateTo(0f, tween(GemMotion.frames(settle), easing = LinearEasing))
        }
    }
    return state
}

/**
 * When not [enabled] the element takes no touch but keeps its merged semantics, so a screen
 * reader still hears it as one item and hears that it is disabled. [onClickLabel] tells a screen
 * reader what a tap does where the element's text does not, and [onLongClickLabel] what holding
 * it offers, which nothing on screen says.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.gemHold(
    state: HoldState,
    onLongClick: (() -> Unit)?,
    onClick: () -> Unit,
    enabled: Boolean = true,
    onClickLabel: String? = null,
    onLongClickLabel: String? = null,
    role: Role? = null,
): Modifier = combinedClickable(
    state.source,
    indication = null,
    enabled = enabled,
    onClickLabel = onClickLabel,
    onLongClickLabel = onLongClickLabel,
    role = role,
    onLongClick = onLongClick,
    onClick = onClick,
)

/**
 * Gives [content] a long press that waits for the second hold stage, [menu] millis, so the
 * selected glow shows before the menu opens instead of after it.
 */
@Composable
fun HoldTiming(menu: Int = GemMotion.HoldMenu, content: @Composable () -> Unit) {
    val base = LocalViewConfiguration.current
    val slower = remember(base, menu) {
        object : ViewConfiguration by base {
            override val longPressTimeoutMillis: Long get() = menu.toLong()
        }
    }
    CompositionLocalProvider(LocalViewConfiguration provides slower, content = content)
}

/**
 * Tells [onHeld] whether any finger is down, from the first pass so it hears touches whichever
 * part of the screen they land on, and without taking them from it. Controls that hide by
 * themselves use it to stay while a finger is on them.
 */
suspend fun PointerInputScope.watchHeld(onHeld: (Boolean) -> Unit) {
    awaitPointerEventScope {
        while (true) onHeld(awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed })
    }
}
