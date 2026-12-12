package io.github.xerootg.gemstone.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import io.github.xerootg.gemstone.motion.GemMotion
import io.github.xerootg.gemstone.motion.HoldTiming

/**
 * How lit something pressed is, from 0 to 1. Whatever takes the touch reports to [source]; the
 * glow is full at once on the touch and goes out evenly once let go ([rememberPressGlow]). Read
 * [level] while drawing, so a press redraws without recomposing.
 */
@Stable
class PressGlow internal constructor() {
    val source = MutableInteractionSource()
    internal val glow = Animatable(0f)
    val level: Float get() = glow.value
}

/** A press glow that goes out over [settle] frames once let go: eight for words, seven for buttons. */
@Composable
fun rememberPressGlow(settle: Int = 8): PressGlow {
    val state = remember { PressGlow() }
    val pressed by state.source.collectIsPressedAsState()
    LaunchedEffect(pressed, settle) {
        if (pressed) state.glow.snapTo(1f) else state.glow.animateTo(0f, pressGlowFade(settle))
    }
    return state
}

/** How a press glow goes out once let go: at an even pace, over [settle] frames. */
fun pressGlowFade(settle: Int): TweenSpec<Float> = tween(GemMotion.frames(settle), easing = LinearEasing)

/**
 * Words that act on a tap and glow while pressed: two blurred copies light at the touch and die
 * away over eight frames after. [touch] shapes the area that takes the tap, around the words at
 * its top left, where the words alone would be too small a target; [modifier] is the words'.
 */
@Composable
fun PressText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    touch: Modifier = Modifier,
    onClick: (() -> Unit)?,
) {
    val glow = rememberPressGlow()
    Box(if (onClick == null) touch else touch.clickable(glow.source, indication = null, role = Role.Button, onClick = onClick)) {
        RowText(text, style, color, modifier, maxLines = maxLines, glow = glow::level)
    }
}

/**
 * An area that lights [glow] on a press, acts on a tap and opens a menu when held. The menu waits
 * for the second stage of a row's hold rather than the system's own long press, so the press reads
 * as one before the menu comes. With no [onTap] a tap does nothing and only the hold acts, and a
 * screen reader is offered only the hold, not a tap that would do nothing.
 * [tapLabel] and [holdLabel] tell a screen reader what each does, which the words do not say.
 * Several areas may share one glow, so words whose drawn lines one box cannot cover still light
 * as one wherever they are touched.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PressHold(
    glow: PressGlow,
    onTap: (() -> Unit)?,
    onHold: () -> Unit,
    tapLabel: String?,
    holdLabel: String,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit = {},
) {
    HoldTiming {
        val touch = if (onTap != null) {
            modifier.combinedClickable(
                glow.source,
                indication = null,
                onClickLabel = tapLabel,
                onLongClickLabel = holdLabel,
                onLongClick = onHold,
                onClick = onTap,
            )
        } else {
            modifier.holdOnly(glow, holdLabel, onHold)
        }
        Box(touch, content = content)
    }
}

/**
 * Takes a press and a hold but no tap: the press lights [glow] as a clickable's would, and the
 * hold, at the long press time in force, buzzes as one does and calls [onHold]. A screen reader
 * hears the words as one node with the hold as its only action.
 */
@Composable
private fun Modifier.holdOnly(glow: PressGlow, holdLabel: String, onHold: () -> Unit): Modifier {
    val hold by rememberUpdatedState(onHold)
    val haptics = LocalHapticFeedback.current
    return semantics(mergeDescendants = true) { onLongClick(holdLabel) { hold(); true } }
        .pointerInput(glow) {
            detectTapGestures(
                onPress = { at ->
                    val press = PressInteraction.Press(at)
                    glow.source.emit(press)
                    // The detector can be cancelled mid-press (the area turns tappable and swaps
                    // in a clickable); the press must still end, or a shared glow stays lit. A
                    // cancelled coroutine cannot suspend, so the end is sent without waiting.
                    var released = false
                    try {
                        released = tryAwaitRelease()
                    } finally {
                        glow.source.tryEmit(if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press))
                    }
                },
                onLongPress = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    hold()
                },
            )
        }
}
