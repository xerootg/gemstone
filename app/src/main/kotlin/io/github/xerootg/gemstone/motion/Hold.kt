package io.github.xerootg.gemstone.motion

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * How lit a held row is: 0 untouched, 1 selected. [deep] is the hold's second stage, 0..1, for
 * the parts that keep building until the menu opens. Read them while drawing so rows do not
 * recompose.
 */
class HoldState {
    internal val source = MutableInteractionSource()
    internal val glow = Animatable(0f)
    internal val deep = Animatable(0f)
    val level: Float get() = glow.value
    val depth: Float get() = deep.value

    /**
     * When the finger now down touched, on the uptime clock, or null with no finger down. A press
     * can be told a while after the touch (a scroller holds it back in case it turns into a
     * scroll), while the long press is timed from the touch, so the stages are timed from it too.
     */
    internal var touchedAt: Long? = null

    /**
     * Lights at [select] millis from the touch; then, with [deepen] past it, builds the second
     * stage evenly until then, so it is full when a long press timed to [deepen] opens the menu.
     */
    internal suspend fun press(select: Int, deepen: Int) {
        // Dark at the touch even when it lands on the tail of the last release's fade, so two
        // quick taps never leave a part-lit row standing until the first stage. The touch itself
        // has already put it out (see [touched]); this covers a press with no touch noted.
        glow.snapTo(0f)
        deep.snapTo(0f)
        val since = touchedAt?.let { (SystemClock.uptimeMillis() - it).coerceAtLeast(0L) } ?: 0L
        delay((select - since).coerceAtLeast(0L))
        glow.snapTo(1f)
        if (deepen > select) {
            // An animation starts on the frame after it is asked for, and the long press lands
            // between frames, so the build ends a little early to be whole when the menu opens.
            val left = deepen - maxOf(select.toLong(), since) - DeepLead
            if (left > 0) deep.animateTo(1f, tween(left.toInt(), easing = LinearEasing)) else deep.snapTo(1f)
        }
    }

    /**
     * Puts the row out at the touch, stopping the last release's fade. A scroller tells the press
     * a moment after the touch, in case it turns into a scroll, and a fade left running until
     * then would still show on a row the finger is already on. Only the lighting waits for the
     * press: a touch that turns into a scroll stays dark.
     */
    internal suspend fun touched() {
        glow.snapTo(0f)
        deep.snapTo(0f)
    }

    /** Goes out over [settle] frames, or at once at zero; with [flash], from full, so a quick tap shows. */
    internal suspend fun letGo(settle: Int, flash: Boolean) {
        if (flash) glow.snapTo(1f)
        if (settle == 0) glow.snapTo(0f) else glow.animateTo(0f, tween(GemMotion.frames(settle), easing = LinearEasing))
    }
}

/** How long before the menu opens the second stage is full, in millis: three frames, so a late frame still shows it whole. */
private val DeepLead = GemMotion.frames(3).toLong()

/**
 * The response of library rows to a finger. Nothing changes at the first touch, so scrolling
 * past a row does not flash it; held for a moment the row lights up as selected, and held
 * longer it opens its menu. On release it settles back over [settle] frames, eight for rows;
 * at zero it goes out at once, as letter markers do. [select] is how long the first stage
 * waits; rows of people and messages answer sooner than library rows. With [flash], a tap let
 * go before the first stage still lights fully and settles back, so the tap visibly answers; a
 * touch that turns into a scroll never lights. With [deepen] (millis from the touch), [HoldState.depth]
 * builds from the first stage to full by then.
 */
@Composable
fun rememberHold(select: Int = GemMotion.HoldSelect, settle: Int = 8, flash: Boolean = false, deepen: Int = 0): HoldState {
    val state = remember { HoldState() }
    LaunchedEffect(state, select, settle, flash, deepen) {
        var running: Job? = null
        // Each change of the press stops whatever the last one started, so a release always
        // starts from what is shown.
        state.source.interactions.collect { interaction ->
            val next: (suspend () -> Unit)? = when (interaction) {
                is PressInteraction.Press -> { { state.press(select, deepen) } }
                is PressInteraction.Release -> { { state.letGo(settle, flash) } }
                is PressInteraction.Cancel -> { { state.letGo(settle, flash = false) } }
                else -> null
            }
            if (next != null) {
                running?.cancel()
                running = launch { next() }
            }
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
): Modifier = pointerInput(state) {
    coroutineScope {
        // Notes when the finger touched and puts out any fade, from the first pass and without
        // taking the touch.
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            state.touchedAt = down.uptimeMillis
            // Started here and now, so a quick tap's flash, told after this, is never put out by it.
            launch(start = CoroutineStart.UNDISPATCHED) { state.touched() }
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
            } while (event.changes.any { it.pressed })
            // Only this gesture's own note, should another node sharing the state have touched since.
            if (state.touchedAt == down.uptimeMillis) state.touchedAt = null
        }
    }
}.combinedClickable(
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
