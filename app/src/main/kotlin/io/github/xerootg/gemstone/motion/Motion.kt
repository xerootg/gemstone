package io.github.xerootg.gemstone.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.util.lerp
import kotlin.math.pow

/**
 * Timing for every transition, in the Zune HD's own terms: durations are counted in frames at
 * 60 per second, distances in units of a canvas 272 wide, and depth is a push away from or
 * toward the viewer, drawn as a scale about the centre of the screen.
 */
object GemMotion {
    private const val Frame = 1000f / 60f

    fun frames(count: Int): Int = (count * Frame).toInt()

    /** Going forward, the leaving and the arriving screen both take this long. */
    val Forward = frames(29)

    /** Going back, likewise. */
    val Back = frames(19)

    /** Home waits for the header word to land, then fades up. */
    val HomeFadeIn = frames(14)

    val HomeSwitch = frames(30)
    val Overlay = frames(15)

    /** Now playing takes longer than an ordinary page, both ways. */
    val NowPlayingForward = frames(34)
    val NowPlayingBack = frames(24)

    /** Moving between sections of a twist page: the old one slides off as the new one slides in. */
    val SectionChange = frames(14)

    /** A part of a list folding away under its heading, or opening out again. */
    val Fold = frames(15)

    /** How far section content slides when the section changes, in units. */
    const val SectionSlide = 80f

    /** A row held this long lights up as selected; held to [HoldMenu] it opens its menu. */
    val HoldSelect = frames(28)
    val HoldMenu = frames(59)

    /** A held letter marker lights up after this long. */
    val MarkerHold = frames(23)

    /** Rows of people and messages answer sooner: selected at 18 frames, menu at 49. */
    val SocialHoldSelect = frames(18)
    val SocialHoldMenu = frames(49)

    /** The messaging page arrives more slowly than other pages. */
    val SocialForward = frames(39)

    /** Viewing distance: something pushed back by z draws at ViewingDistance / (ViewingDistance + z). */
    const val ViewingDistance = 1000f

    fun depthScale(z: Float): Float = ViewingDistance / (ViewingDistance + z)

    /**
     * The depth that draws a part at [scale]: the inverse of [depthScale]. A depth move eases
     * its scale, so this is where the part is at each point of the move.
     */
    fun depthOf(scale: Float): Float = ViewingDistance / scale - ViewingDistance

    /** Delay between consecutive rows fading in, as a share of the arrival. */
    const val Stagger = 0.035f
    const val MaxSlot = 10
}

/** Fast start, long settle. [strength] runs 0..100; the device uses 50 to 60 almost everywhere. */
class Settle(strength: Int) : Easing {
    private val power = 1f + strength / 40f

    override fun transform(fraction: Float): Float = 1f - (1f - fraction.coerceIn(0f, 1f)).pow(power)

    companion object {
        val Soft = Settle(50)
        val Standard = Settle(60)
        val Firm = Settle(80)
        val Hard = Settle(100)
    }
}

/** Slow start, fast finish: the mirror of [Settle], for fades that hold back before they go. */
class Accel(strength: Int) : Easing {
    private val power = 1f + strength / 40f

    override fun transform(fraction: Float): Float = fraction.coerceIn(0f, 1f).pow(power)

    companion object {
        val Firm = Accel(80)
    }
}

/** [count] canvas units in pixels on a screen [screenWidthPx] wide (the canvas is 272 units wide). */
fun canvasPx(count: Float, screenWidthPx: Float): Float = count * screenWidthPx / 272f

/** [count] canvas units in pixels for the layer being drawn. */
fun GraphicsLayerScope.units(count: Float, screenWidthPx: Float): Float = canvasPx(count, screenWidthPx)

enum class Phase { Idle, EnterForward, ExitForward, EnterBack, ExitBack }

/**
 * Where a hero started: the tapped word that becomes the next screen's giant header, and the
 * tapped picture that becomes its header picture. Either may be missing; what is missing fades
 * in where it rests instead of flying.
 */
data class HeroOrigin(val key: String, val bounds: Rect?, val picture: Rect? = null)

/**
 * What a screen needs to animate itself. [progress] runs 0..1 over this screen's own part of
 * the transition. [hero] is set on the screen whose header flies and [heroProgress] times that
 * flight; [hiddenHeroKey] is set on the screen that owns the tapped word, which stays hidden
 * while the header stands in for it.
 */
class TransitionScope(
    val phase: Phase,
    val progress: () -> Float,
    val hero: HeroOrigin? = null,
    val hiddenHeroKey: String? = null,
    val heroProgress: () -> Float = progress,
    val screenWidthPx: Float = 1080f,
    val screenHeightPx: Float = 1920f,
    /** How long this screen's own part of the transition lasts, so parts can time themselves in frames. */
    val phaseMillis: Int = GemMotion.Forward,
    /**
     * This screen is on its way out. Usually the phase says so too, but during a page flip
     * the parts are told to hold still, and a screen may still need to know it is going.
     */
    val departing: Boolean = false,
)

val LocalTransition = compositionLocalOf { TransitionScope(Phase.Idle, { 1f }) }

/**
 * The system's "remove animations" is on. Motion the launcher runs for itself on a fixed clock,
 * which that setting does not slow, such as a long line scrolling sideways, stays still then.
 */
val LocalAnimationsRemoved = compositionLocalOf { false }

/**
 * The block of content under a header. It arrives from behind and below, leaves toward the
 * viewer, and on the way back does the reverse: every move is in depth, never sideways.
 * [rise] is how far below its place it starts, in units; the messaging page rises further.
 * While [stillLeavingForward] says so (read as the block is drawn, so it may follow the section
 * in view), the block holds still as the user goes deeper.
 */
fun Modifier.gemContent(rise: Float = 65f, stillLeavingForward: () -> Boolean = { false }): Modifier = composed {
    val transition = LocalTransition.current
    val tilt = LocalTilt.current
    graphicsLayer {
        val p = transition.progress()
        val width = transition.screenWidthPx
        // The scale the block is drawn at, which says how far behind the glass it is.
        val drawn = when (transition.phase) {
            Phase.Idle -> 1f
            Phase.EnterForward -> {
                val e = Settle.Standard.transform(p)
                val scale = lerp(GemMotion.depthScale(300f), 1f, e)
                scaleX = scale
                scaleY = scale
                translationY = units(rise, width) * (1f - e)
                alpha = e
                scale
            }
            Phase.ExitForward -> if (stillLeavingForward()) 1f else {
                val e = Settle.Soft.transform(p)
                val scale = lerp(1f, GemMotion.depthScale(-300f), e)
                scaleX = scale
                scaleY = scale
                alpha = 1f - e
                scale
            }
            Phase.EnterBack -> {
                val e = Settle.Soft.transform(p)
                val scale = lerp(GemMotion.depthScale(-200f), 1f, e)
                scaleX = scale
                scaleY = scale
                alpha = e
                scale
            }
            Phase.ExitBack -> {
                val e = Settle.Standard.transform(p)
                val scale = lerp(1f, GemMotion.depthScale(200f), e)
                scaleX = scale
                scaleY = scale
                translationY = units(65f, width) * e
                alpha = 1f - e
                scale
            }
        }
        turnInDepth(tilt, GemMotion.depthOf(drawn), width)
    }
}

/**
 * Home's menu and quick list. They leave and first appear like any content, but when the user
 * comes back they only fade up, late, once the header word has landed in its place.
 */
fun Modifier.gemHomeContent(): Modifier = composed {
    val transition = LocalTransition.current
    if (transition.phase != Phase.EnterBack) return@composed gemContent()
    graphicsLayer {
        val p = transition.progress()
        alpha = if (p <= 0f) 0f else lerp(0.4f, 1f, p)
    }
}

/**
 * Rows fade in one after another as their screen arrives. [slot] is the row's visual order
 * from the top; it is read during drawing, so it may depend on scroll position.
 */
fun Modifier.gemItem(slot: () -> Int): Modifier = composed {
    val transition = LocalTransition.current
    graphicsLayer {
        if (transition.phase != Phase.EnterForward) return@graphicsLayer
        val start = slot().coerceIn(0, GemMotion.MaxSlot) * GemMotion.Stagger
        alpha = ((transition.progress() - start) / (1f - GemMotion.MaxSlot * GemMotion.Stagger)).coerceIn(0f, 1f)
    }
}

fun Modifier.gemItem(slot: Int): Modifier = gemItem { slot }

/**
 * Tap and long-press with the Zune press response: a highlight lights up behind the element
 * while it is held and fades when released. No ripple, no movement. [role] tells a screen reader
 * what kind of control it is, where that is not plain from the element itself.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.gemPress(
    enabled: Boolean = true,
    highlight: Color = Color.Unspecified,
    role: Role? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val glow = remember { Animatable(0f) }
    LaunchedEffect(pressed) {
        if (pressed) glow.snapTo(1f) else glow.animateTo(0f, tween(GemMotion.frames(8), easing = LinearEasing))
    }
    this
        .drawBehind {
            if (highlight != Color.Unspecified && glow.value > 0f) drawRect(highlight, alpha = 0.16f * glow.value)
        }
        .combinedClickable(
            interactionSource = source,
            indication = null,
            enabled = enabled,
            role = role,
            onLongClickLabel = onLongClickLabel,
            onLongClick = onLongClick,
            onClick = onClick,
        )
}

/** Runs 0..1 once when an overlay (context menu, letter picker) appears. */
@Composable
fun rememberArrival(millis: Int = GemMotion.Overlay): () -> Float {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(Unit) { anim.animateTo(1f, tween(millis, easing = LinearEasing)) }
    return { anim.value }
}
