package io.github.xerootg.zunelauncher.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/**
 * Timing and curves for every Zune transition. Elements leave fast and arrive on a long,
 * soft deceleration, one after another from the top of the screen down.
 */
object ZuneMotion {
    const val NavMillis = 560
    val Arrive = CubicBezierEasing(0.08f, 0.82f, 0.17f, 1f)
    val Leave = CubicBezierEasing(0.6f, 0f, 0.9f, 0.4f)

    /** Delay between consecutive elements, and the share of the phase each one animates for. */
    const val Stagger = 0.075f
    const val Window = 0.5f
    const val MaxSlot = 9

    /** The leaving screen uses the first part of the transition, the arriving screen the rest. */
    const val LeaveEnd = 0.5f
    const val ArriveStart = 0.22f
}

enum class Phase { Idle, EnterForward, ExitForward, EnterBack, ExitBack }

/** Where a hero label started: the tapped menu word that becomes the next screen's giant header. */
data class HeroOrigin(val key: String, val bounds: Rect)

/**
 * What a screen needs to animate itself. [progress] already runs 0..1 over this screen's own
 * part of the transition. [hero] is set on the screen whose header flies; [hiddenHeroKey] on the
 * screen that owns the tapped label, which stays hidden while the header stands in for it.
 */
class TransitionScope(
    val phase: Phase,
    val progress: () -> Float,
    val hero: HeroOrigin? = null,
    val hiddenHeroKey: String? = null,
    /** The whole transition, 0..1. The flying header uses it so it never leaves a gap. */
    val clock: () -> Float = { 1f },
)

val LocalTransition = compositionLocalOf { TransitionScope(Phase.Idle, { 1f }) }

internal fun staggered(progress: Float, slot: Int): Float {
    val start = slot.coerceIn(0, ZuneMotion.MaxSlot) * ZuneMotion.Stagger
    return ((progress - start) / ZuneMotion.Window).coerceIn(0f, 1f)
}

/**
 * Makes an element take part in screen transitions. [slot] is its visual order from the top of
 * the screen; it is read during drawing, so it may depend on scroll position.
 */
fun Modifier.zuneItem(slot: () -> Int): Modifier = composed {
    val transition = LocalTransition.current
    graphicsLayer {
        val phase = transition.phase
        if (phase == Phase.Idle) return@graphicsLayer
        val local = staggered(transition.progress(), slot())
        val travel = 220.dp.toPx()
        transformOrigin = TransformOrigin(0f, 0.5f)
        cameraDistance = 16f * density
        when (phase) {
            Phase.EnterForward -> {
                val e = ZuneMotion.Arrive.transform(local)
                translationX = (1f - e) * travel
                rotationY = (1f - e) * -50f
                alpha = (local * 2.5f).coerceAtMost(1f)
            }
            Phase.ExitForward -> {
                val e = ZuneMotion.Leave.transform(local)
                translationX = -e * travel
                rotationY = e * 50f
                alpha = 1f - e
            }
            Phase.EnterBack -> {
                val e = ZuneMotion.Arrive.transform(local)
                translationX = -(1f - e) * travel
                rotationY = (1f - e) * 50f
                alpha = (local * 2.5f).coerceAtMost(1f)
            }
            Phase.ExitBack -> {
                val e = ZuneMotion.Leave.transform(local)
                translationX = e * travel
                rotationY = e * -50f
                alpha = 1f - e
            }
            Phase.Idle -> Unit
        }
    }
}

fun Modifier.zuneItem(slot: Int): Modifier = zuneItem { slot }

/** Tap and long-press with the Zune press response: the element sinks slightly, no ripple. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.zunePress(
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.94f else 1f, spring(stiffness = 900f), label = "press")
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            transformOrigin = TransformOrigin(0.1f, 0.5f)
        }
        .combinedClickable(
            interactionSource = source,
            indication = null,
            enabled = enabled,
            onLongClick = onLongClick,
            onClick = onClick,
        )
}

/** Plays the staggered arrival once when an overlay (menu, jump list) appears. */
@androidx.compose.runtime.Composable
fun rememberArrival(millis: Int = 420): () -> Float {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        anim.animateTo(1f, androidx.compose.animation.core.tween(millis, easing = androidx.compose.animation.core.LinearEasing))
    }
    return { anim.value }
}
