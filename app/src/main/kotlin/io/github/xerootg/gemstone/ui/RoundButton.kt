package io.github.xerootg.gemstone.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import android.graphics.BlurMaskFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import io.github.xerootg.gemstone.motion.GemMotion
import kotlinx.coroutines.delay

enum class GemIcon { Play, Pause, Add, Back, Forward, Shuffle, Repeat, Previous, Next, Send, VolumeUp, VolumeDown, Heart, HeartFull, HeartBroken, FromStart, JumpBack, JumpAhead, Install, Remove, Open, More, ZoomIn, ZoomOut, Mix, NoiseOff, NoiseCancelling, NoiseTransparency, NoiseAdaptive, Sleep, Done, Flag, Phone, PhoneDown, Keypad, Speaker, Mic, PersonAdd }

/**
 * Sizes of one kind of round button, in units: the touch cell, the icon's box, the hairline
 * ring inside it and the halo that lights up on press. A ring of zero draws none. [look] says
 * where the ring sits in its box and how the halo lights; [shadow] is how dark a ring of the
 * page's colour is drawn just outside the white one, to part it from a picture behind, and
 * [backRing] a wider, softer one behind the button that reads as its drop shadow. [glowOut] is
 * how many frames the halo takes to fade once let go.
 */
class RoundSpec(
    val cellWidth: Float,
    val cellHeight: Float,
    val icon: Float,
    val ring: Float,
    val halo: Float,
    val look: RingLook = RingLook.Toolbar,
    val shadow: Float = 0f,
    val backRing: BackRing? = null,
    val glowOut: Int = 7,
) {
    companion object {
        /** Play, add and the like in a page's toolbar. */
        val Toolbar = RoundSpec(100f, 56f, 64f, 56f, 80f)

        /**
         * The play button at the left of artist and genre rows: small, its middle above the
         * row's, drawn a little larger as it stands slightly in front of the row. Its touch cell
         * stops where the name starts, so a tap on the name's first letters opens the row instead
         * of playing it. A faint dark ring wider than the button lies behind it.
         */
        val Row = RoundSpec(52f, 64f, 45f, 37f, 60f, RingLook.Inset, backRing = BackRing(48f, 0.15f))

        /**
         * The small play button in an album's corner: a dark ring hugging the white one, and a
         * wider one dropped a little down and to the right, so it stands out on a white cover.
         */
        val Corner = RoundSpec(48f, 48f, 48f, 40f, 64f, RingLook.Inset, shadow = 0.2f, backRing = BackRing(48f, 0.15f, dx = 2f, dy = 3f))

        /** A strip's play button: a 40-unit ring in a cell as tall as the menu row beside it. */
        val Strip = RoundSpec(52f, 64f, 48f, 40f, 64f, glowOut = 8)

        /**
         * Now playing's back button. It rests a little in front of the page, so its icon, ring
         * and halo draw a ninth larger than the 72-unit button they stand for, and further out
         * from the middle of the screen; its touch cell stays where the button would be.
         */
        val Back = RoundSpec(80f, 80f, 80f, 80f, 116f)

        /**
         * Shuffle, repeat and rating under now playing. They rest a little behind the page, so
         * their icon and ring draw smaller than a 44-unit icon in a 36 ring.
         */
        val Control = RoundSpec(64f, 64f, 42f, 35f, 65f)

        /**
         * Previous and next on now playing's always-shown row: a step up from shuffle and
         * repeat. The cells are 100 wide, as a toolbar's are, so the three icons stand on the
         * same columns as the controls under them.
         */
        val NowPlayingSkip = RoundSpec(100f, 80f, 56f, 48f, 80f)

        /** Play and pause between them, the largest of the three. */
        val NowPlayingPlay = RoundSpec(100f, 80f, 72f, 64f, 96f)

        /** The video player's play and pause, between previous and next. */
        val VideoPlay = RoundSpec(152f, 64f, 64f, 56f, 80f)

        /** The video player's previous and next: tall cells, the icon without a ring. */
        val VideoSkip = RoundSpec(80f, 120f, 64f, 0f, 80f)

        /**
         * The same on an upright phone, narrower so the three fit across 272 units, the icon
         * as wide as its cell so the outer two stop at the canvas edges.
         */
        val VideoSkipUpright = RoundSpec(60f, 120f, 60f, 0f, 80f)

        /** The video player's zoom between fitting the picture and filling the screen. */
        val VideoZoom = RoundSpec(48f, 48f, 56f, 40f, 72f)

        /** The video player's back button. */
        val VideoBack = RoundSpec(88f, 88f, 80f, 80f, 112f)

        /** The picture viewer's slideshow play and pause, in the middle of the screen. */
        val Slideshow = RoundSpec(108f, 108f, 88f, 88f, 112f)

        /** The icon at the left of a full-width action row, such as send. */
        val Wide = RoundSpec(64f, 64f, 64f, 56f, 80f)

        /** The button under a list that reads more of it. */
        val Expand = RoundSpec(70f, 70f, 64f, 56f, 80f)

        /** Play and pause in the middle of now playing's transport. */
        val TransportPlay = RoundSpec(112f, 112f, 88f, 88f, 112f)

        /** The transport's previous and next: tall cells either side of play, the icon without a ring. */
        val TransportSkip = RoundSpec(120f, 240f, 88f, 0f, 112f)

        /** The transport's volume up and down: bands the width of the screen, the icon without a ring. */
        val TransportVolume = RoundSpec(272f, 184f, 88f, 0f, 112f)
    }
}

/**
 * The one recipe every icon button follows: an icon inside a thin ring, and on press a soft
 * halo around it. The halo lights at the touch (or [glowDelay] frames into it) and fades over
 * the spec's [RoundSpec.glowOut] frames when released. [iconAlpha] and [ringAlpha] carry states
 * such as "off". The icon stands in the middle of its cell unless [iconAlignment] and
 * [iconPadding] place it elsewhere, as in a tall cell whose icon keeps to the side nearer the
 * middle of the screen. [caption] is a few characters in the middle of the ring, over the icon
 * or, with no [icon], alone: the seconds a jump covers, or the speed spoken word plays at. [iconOffset] moves the drawn button off the
 * middle of its cell, for a button that rests partly off the screen while its cell stays whole.
 * With [backTap] the button's layer is at the back: it is drawn exactly as it would be, whatever
 * [enabled] says, and a tap on its ring (or, with none, its icon's box) calls [backTap] instead of
 * [onClick], with no halo and nothing for a screen reader, as a tap anywhere else drawn on a layer
 * at the back would; a tap on the rest of its cell, where nothing is drawn, passes to what is under it.
 * [onHold], with [holdLabel] for a screen reader, is what a long press does; it works while the
 * button is greyed too.
 */
@Composable
fun RoundButton(
    icon: GemIcon?,
    spec: RoundSpec,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    iconAlpha: Float = 1f,
    ringAlpha: Float = 1f,
    glowDelay: Int = 0,
    badge: String? = null,
    description: String? = null,
    iconAlignment: Alignment = Alignment.Center,
    iconPadding: PaddingValues = PaddingValues(),
    caption: String? = null,
    iconOffset: DpOffset = DpOffset.Zero,
    backTap: (() -> Unit)? = null,
    onHold: (() -> Unit)? = null,
    holdLabel: String? = null,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val glow = remember { Animatable(0f) }
    LaunchedEffect(pressed) {
        if (pressed) {
            if (glowDelay > 0) delay(GemMotion.frames(glowDelay).toLong())
            glow.snapTo(1f)
        } else {
            glow.animateTo(0f, tween(GemMotion.frames(spec.glowOut), easing = LinearEasing))
        }
    }
    val dim = if (enabled) 1f else 0.4f
    // Its own source, so a tap on a layer at the back never lights the halo.
    val backSource = remember { MutableInteractionSource() }
    Box(
        modifier
            .size(DpSize(gemUnits(spec.cellWidth), gemUnits(spec.cellHeight)))
            .then(
                if (backTap == null) {
                    Modifier
                        .then(
                            if (onHold == null) {
                                Modifier.clickable(source, indication = null, enabled = enabled, onClick = onClick)
                            } else {
                                // A hold works even while a tap cannot: it opens somewhere else, not the button's own action.
                                // Greyed, a press lights nothing (its own source) and a screen reader hears the tap as unavailable.
                                Modifier.combinedClickable(
                                    if (enabled) source else backSource,
                                    indication = null,
                                    onClickLabel = if (enabled) null else "unavailable",
                                    onLongClickLabel = holdLabel,
                                    onLongClick = onHold,
                                ) { if (enabled) onClick() }
                            },
                        )
                        .semantics { if (description != null) contentDescription = description }
                } else {
                    // Nothing for a screen reader; the tap is taken by the drawn button below.
                    Modifier.clearAndSetSemantics {}
                },
            ),
    ) {
        val iconSize = gemUnits(spec.icon)
        Box(Modifier.align(iconAlignment).padding(iconPadding).offset(iconOffset.x, iconOffset.y).size(iconSize), contentAlignment = Alignment.Center) {
            RoundGlyph(icon, spec, palette.text, { glow.value }, iconAlpha * dim, ringAlpha * dim)
            if (backTap != null) {
                // At the back only what is drawn takes the tap: the ring, or the icon's box for a
                // button without one. The rest of the cell is empty there, so a tap on it reaches
                // whatever lies drawn under it.
                Box(
                    Modifier
                        .size(gemUnits(if (spec.ring > 0f) minOf(spec.ring, spec.icon) else spec.icon))
                        .clip(CircleShape)
                        // Touch only, as it is nothing for a screen reader: no keyboard focus either.
                        .focusProperties { canFocus = false }
                        .clickable(backSource, indication = null, onClick = backTap),
                )
            }
            if (badge != null) {
                // Repeat-one's small "1", on the ring line at the icon's upper left.
                GemText(
                    badge,
                    GemType.Badge.copy(fontWeight = FontWeight.Black),
                    Modifier.offset(x = -iconSize * 0.285f, y = -iconSize * 0.3f),
                    color = palette.text.copy(alpha = Dimmed),
                )
            }
            if (caption != null) GemText(caption, GemType.Badge, color = palette.text.copy(alpha = iconAlpha * dim))
        }
    }
}

/**
 * The drawn part of a round button: the halo lit by [glow], the ring and the icon, centred
 * where it is placed. Shared by every button that wears the round recipe, whatever its cell.
 * A button without a ring has no round halo either: pressed, only a soft glowing copy of its
 * icon lights behind it.
 */
@Composable
fun RoundGlyph(icon: GemIcon?, spec: RoundSpec, color: Color, glow: () -> Float, iconAlpha: Float = 1f, ringAlpha: Float = 1f) {
    val shade = LocalPalette.current.background
    val starHalo = LocalFirmwareChrome.current.starHalo
    val oneUnit = gemUnits(1f)
    val iconSize = gemUnits(spec.icon)
    val ring = gemUnits(spec.ring)
    // The halo is larger than the cell it lights; required, or the cell would clamp it. The
    // icon's outline and the glow's blurred paint are built once per size, not every frame of
    // a press.
    Spacer(
        Modifier.requiredSize(gemUnits(spec.halo)).drawWithCache {
            val unit = oneUnit.toPx()
            val box = iconSize.toPx()
            val outline = icon?.let { iconPath(it, box) }
            val blurred = if (spec.ring == 0f && outline != null) BlurredIcon(outline, GlowBlur * unit) else null
            val haloPx = size.minDimension.roundToInt()
            val haloOffset = IntOffset(((size.width - haloPx) / 2f).roundToInt(), ((size.height - haloPx) / 2f).roundToInt())
            val haloSize = IntSize(haloPx, haloPx)
            onDrawBehind {
                val g = glow()
                if (g > 0f && blurred != null) {
                    translate(center.x - box / 2f, center.y - box / 2f) { blurred.draw(this, color.copy(alpha = GlowAlpha * g)) }
                } else if (g > 0f && starHalo != null && haloPx > 0) {
                    drawImage(
                        image = starHalo,
                        dstOffset = haloOffset,
                        dstSize = haloSize,
                        alpha = (g * 0.9f).coerceIn(0f, 1f),
                        colorFilter = ColorFilter.tint(color, BlendMode.SrcIn),
                    )
                } else if (g > 0f) {
                    val stops = spec.look.halo.map { (at, alpha) -> at to color.copy(alpha = alpha * g) }.toTypedArray()
                    drawCircle(Brush.radialGradient(*stops, center = center, radius = size.minDimension / 2f), radius = size.minDimension / 2f)
                }
                spec.backRing?.let { back ->
                    val size = back.size * unit
                    val at = Offset(center.x + back.dx * unit, center.y + back.dy * unit)
                    // Its outer edge, before the soft fall-off, is the size given.
                    drawRing(shade.copy(alpha = back.alpha), size / 2f - size * RingThickness, size * RingThickness, unit * BackRingFeather, at)
                }
                if (spec.ring > 0f) {
                    val radius = ring.toPx() / 2f * spec.look.ringAt
                    val half = ring.toPx() * RingThickness / 2f
                    if (spec.shadow > 0f) drawRing(shade.copy(alpha = spec.shadow), radius + unit, half * 2f, unit)
                    drawRing(color.copy(alpha = maxOf(ringAlpha, g)), radius, half, unit * RingFeather)
                }
                if (outline == null) return@onDrawBehind
                translate(center.x - box / 2f, center.y - box / 2f) {
                    drawPath(outline, color.copy(alpha = maxOf(iconAlpha, g)))
                }
            }
        },
    )
}

/**
 * A soft ring of the page's colour behind a round button, as its shadow: [size] units across,
 * [alpha] dark, its middle [dx] and [dy] units right of and below the button's.
 */
class BackRing(val size: Float, val alpha: Float, val dx: Float = 0f, val dy: Float = 0f)

/** How soft a back ring's edges are, in units. */
private const val BackRingFeather = 2f

/** How bright and how wide, in units, a ring-less button's glowing icon is. */
private const val GlowAlpha = 0.8f
private const val GlowBlur = 6f

/** The ring's thickness as a share of its box, and how far its edges soften, in units. */
private const val RingThickness = 0.043f
private const val RingFeather = 1f

/**
 * A ring of [colour] whose middle is [radius] from [at] (the middle of the space drawn in unless
 * given), [half] thick to either side, softened over [feather] at each edge.
 */
private fun DrawScope.drawRing(colour: Color, radius: Float, half: Float, feather: Float, at: Offset = center) {
    val ring = RingStops(radius, half, feather)
    drawCircle(
        Brush.radialGradient(
            ring.inner to colour.copy(alpha = 0f),
            ring.solidFrom to colour,
            ring.solidTo to colour,
            1f to colour.copy(alpha = 0f),
            center = at,
            radius = ring.outer,
        ),
        radius = ring.outer,
        center = at,
    )
}


/**
 * An icon's [outline] blurred by [blur] pixels, as the glow behind a pressed button that has no
 * ring. The blur is a mask filter on the frame's own canvas: from Android 9, the oldest the
 * launcher runs on, the hardware renderer draws through Skia and applies it.
 */
private class BlurredIcon(outline: Path, blur: Float) {
    private val path = outline.asAndroidPath()
    private val paint = Paint().asFrameworkPaint().apply {
        isAntiAlias = true
        maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
    }

    fun draw(scope: DrawScope, color: Color) {
        paint.color = color.toArgb()
        scope.drawIntoCanvas { it.nativeCanvas.drawPath(path, paint) }
    }
}

/**
 * [icon]'s outline in a [box]-sized square from the top left. The glyphs are small in their box,
 * because the ring is drawn inside the same box around them. Each glyph is one path of outlines
 * that never cross or overlap ([Glyphs]), filled once, so a colour's alpha falls on the finished
 * icon as a single layer and no part of it shows brighter than another.
 */
private fun iconPath(icon: GemIcon, box: Float): Path {
    val c = box / 2f
    val r = box * 0.17f
    return Path().apply {
        fillType = PathFillType.EvenOdd
        for (outline in Glyphs.of(icon).outlines) {
            outline.forEachIndexed { i, p ->
                if (i == 0) moveTo(c + p.x * r, c + p.y * r) else lineTo(c + p.x * r, c + p.y * r)
            }
            close()
        }
    }
}

/**
 * One icon drawn alone, [size] across, with no ring, halo or touch: a quiet mark beside text,
 * such as the one on a row whose item is kept on the phone.
 */
@Composable
fun GlyphMark(icon: GemIcon, size: Dp, color: Color, modifier: Modifier = Modifier) {
    Spacer(
        modifier.size(size).drawWithCache {
            val outline = iconPath(icon, this.size.minDimension)
            onDrawBehind { drawPath(outline, color) }
        },
    )
}
