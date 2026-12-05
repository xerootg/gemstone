package io.github.xerootg.zunelauncher.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import io.github.xerootg.zunelauncher.motion.ZuneMotion
import kotlinx.coroutines.delay

enum class ZuneIcon { Play, Pause, Add, Back, Shuffle, Repeat, Previous, Next, Send, VolumeUp, VolumeDown, Heart, HeartFull, HeartBroken, FromStart, JumpBack, JumpAhead, Install, Open, More }

/**
 * Sizes of one kind of round button, in units: the touch cell, the icon's box, the hairline
 * ring inside it and the halo that lights up on press. A ring of zero draws none. [look] says
 * where the ring sits in its box and how the halo lights; [shadow] is how dark a ring of the
 * page's colour is drawn just outside the white one, to part it from a picture behind.
 */
class RoundSpec(
    val cellWidth: Float,
    val cellHeight: Float,
    val icon: Float,
    val ring: Float,
    val halo: Float,
    val look: RingLook = RingLook.Toolbar,
    val shadow: Float = 0f,
) {
    companion object {
        /** Play, add and the like in a page's toolbar. */
        val Toolbar = RoundSpec(100f, 56f, 64f, 56f, 80f)

        /**
         * The play button at the left of artist and genre rows: small, its middle above the
         * row's. Its touch cell stops where the name starts, so a tap on the name's first
         * letters opens the row instead of playing it.
         */
        val Row = RoundSpec(52f, 64f, 44f, 36f, 60f, RingLook.Inset, shadow = 0.15f)

        /** The small play button in an album's corner. */
        val Corner = RoundSpec(48f, 48f, 48f, 40f, 64f, RingLook.Inset, shadow = 0.2f)

        /** Now playing's back button. */
        val Back = RoundSpec(80f, 80f, 72f, 72f, 104f)

        /** Shuffle, repeat and rating under now playing. */
        val Control = RoundSpec(64f, 64f, 44f, 36f, 68f)

        /** Previous and next on now playing's always-shown row: a step up from shuffle and repeat. */
        val NowPlayingSkip = RoundSpec(72f, 80f, 56f, 48f, 80f)

        /** Play and pause between them, the largest of the three. */
        val NowPlayingPlay = RoundSpec(96f, 80f, 72f, 64f, 96f)

        /** The video player's play and pause, between previous and next. */
        val VideoPlay = RoundSpec(152f, 64f, 64f, 56f, 80f)

        /** The video player's previous and next: tall cells, the icon without a ring. */
        val VideoSkip = RoundSpec(80f, 120f, 64f, 0f, 80f)

        /** The video player's back button. */
        val VideoBack = RoundSpec(88f, 88f, 80f, 80f, 112f)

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
 * seven frames when released. [iconAlpha] and [ringAlpha] carry states such as "off". The icon
 * stands in the middle of its cell unless [iconAlignment] and [iconPadding] place it elsewhere,
 * as in a tall cell whose icon keeps to the side nearer the middle of the screen. [caption] is a
 * few characters in the middle of the ring, over the icon or, with no [icon], alone: the seconds
 * a jump covers, or the speed spoken word plays at.
 */
@Composable
fun RoundButton(
    icon: ZuneIcon?,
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
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val glow = remember { Animatable(0f) }
    LaunchedEffect(pressed) {
        if (pressed) {
            if (glowDelay > 0) delay(ZuneMotion.frames(glowDelay).toLong())
            glow.snapTo(1f)
        } else {
            glow.animateTo(0f, tween(ZuneMotion.frames(7), easing = LinearEasing))
        }
    }
    val dim = if (enabled) 1f else 0.4f
    Box(
        modifier
            .size(DpSize(zuneUnits(spec.cellWidth), zuneUnits(spec.cellHeight)))
            .clickable(source, indication = null, enabled = enabled, onClick = onClick)
            .semantics { if (description != null) contentDescription = description },
    ) {
        val iconSize = zuneUnits(spec.icon)
        Box(Modifier.align(iconAlignment).padding(iconPadding).size(iconSize), contentAlignment = Alignment.Center) {
            RoundGlyph(icon, spec, palette.text, { glow.value }, iconAlpha * dim, ringAlpha * dim)
            if (badge != null) {
                // Repeat-one's small "1", tucked in at the icon's upper left.
                ZuneText(
                    badge,
                    ZuneType.Badge,
                    Modifier.offset(x = -iconSize * 0.2f, y = -iconSize * 0.2f),
                    color = palette.text.copy(alpha = 0.6f),
                )
            }
            if (caption != null) ZuneText(caption, ZuneType.Badge, color = palette.text.copy(alpha = iconAlpha * dim))
        }
    }
}

/**
 * The drawn part of a round button: the halo lit by [glow], the ring and the icon, centred
 * where it is placed. Shared by every button that wears the round recipe, whatever its cell.
 */
@Composable
fun RoundGlyph(icon: ZuneIcon?, spec: RoundSpec, color: Color, glow: () -> Float, iconAlpha: Float = 1f, ringAlpha: Float = 1f) {
    val shade = LocalPalette.current.background
    val oneUnit = zuneUnits(1f)
    val iconSize = zuneUnits(spec.icon)
    val ring = zuneUnits(spec.ring)
    // The halo is larger than the cell it lights; required, or the cell would clamp it.
    Canvas(Modifier.requiredSize(zuneUnits(spec.halo))) {
        val g = glow()
        val unit = oneUnit.toPx()
        if (g > 0f) {
            val stops = spec.look.halo.map { (at, alpha) -> at to color.copy(alpha = alpha * g) }.toTypedArray()
            drawCircle(Brush.radialGradient(*stops, center = center, radius = size.minDimension / 2f), radius = size.minDimension / 2f)
        }
        if (spec.ring > 0f) {
            val radius = ring.toPx() / 2f * spec.look.ringAt
            val half = ring.toPx() * RingThickness / 2f
            if (spec.shadow > 0f) drawRing(shade.copy(alpha = spec.shadow), radius + unit, half * 2f, unit)
            drawRing(color.copy(alpha = maxOf(ringAlpha, g)), radius, half, unit * RingFeather)
        }
        if (icon == null) return@Canvas
        val box = iconSize.toPx()
        translate(center.x - box / 2f, center.y - box / 2f) {
            drawIcon(icon, color.copy(alpha = maxOf(iconAlpha, g)), box)
        }
    }
}

/** The ring's thickness as a share of its box, and how far its edges soften, in units. */
private const val RingThickness = 0.043f
private const val RingFeather = 1f

/** A ring of [colour] whose middle is [radius] from the centre, [half] thick to either side, softened over [feather] at each edge. */
private fun DrawScope.drawRing(colour: Color, radius: Float, half: Float, feather: Float) {
    val ring = RingStops(radius, half, feather)
    drawCircle(
        Brush.radialGradient(
            ring.inner to colour.copy(alpha = 0f),
            ring.solidFrom to colour,
            ring.solidTo to colour,
            1f to colour.copy(alpha = 0f),
            center = center,
            radius = ring.outer,
        ),
        radius = ring.outer,
    )
}

/**
 * Draws [icon] in a [box]-sized square from the top left. The glyphs are small in their box,
 * because the ring is drawn inside the same box around them.
 */
fun DrawScope.drawIcon(icon: ZuneIcon, color: Color, box: Float) {
    val c = box / 2f
    val r = box * 0.17f
    val line = Stroke(width = box * 0.05f, cap = StrokeCap.Round)
    when (icon) {
        ZuneIcon.Play -> drawPath(
            Path().apply {
                moveTo(c - r * 0.7f, c - r)
                lineTo(c + r, c)
                lineTo(c - r * 0.7f, c + r)
                close()
            },
            color,
        )
        ZuneIcon.Pause -> {
            val w = r * 0.55f
            drawRect(color, Offset(c - r * 0.8f, c - r), Size(w, r * 2f))
            drawRect(color, Offset(c + r * 0.8f - w, c - r), Size(w, r * 2f))
        }
        ZuneIcon.Add, ZuneIcon.VolumeUp -> {
            drawLine(color, Offset(c - r, c), Offset(c + r, c), line.width, StrokeCap.Round)
            drawLine(color, Offset(c, c - r), Offset(c, c + r), line.width, StrokeCap.Round)
        }
        ZuneIcon.VolumeDown -> drawLine(color, Offset(c - r, c), Offset(c + r, c), line.width, StrokeCap.Round)
        ZuneIcon.Back -> {
            drawLine(color, Offset(c - r, c), Offset(c + r, c), line.width, StrokeCap.Round)
            drawLine(color, Offset(c - r, c), Offset(c - r * 0.3f, c - r * 0.7f), line.width, StrokeCap.Round)
            drawLine(color, Offset(c - r, c), Offset(c - r * 0.3f, c + r * 0.7f), line.width, StrokeCap.Round)
        }
        ZuneIcon.Shuffle -> {
            val path = Path().apply {
                moveTo(c - r, c - r * 0.6f)
                cubicTo(c, c - r * 0.6f, c, c + r * 0.6f, c + r, c + r * 0.6f)
                moveTo(c - r, c + r * 0.6f)
                cubicTo(c, c + r * 0.6f, c, c - r * 0.6f, c + r, c - r * 0.6f)
            }
            drawPath(path, color, style = line)
            for (y in listOf(c - r * 0.6f, c + r * 0.6f)) {
                drawLine(color, Offset(c + r, y), Offset(c + r * 0.6f, y - r * 0.35f), line.width, StrokeCap.Round)
                drawLine(color, Offset(c + r, y), Offset(c + r * 0.6f, y + r * 0.35f), line.width, StrokeCap.Round)
            }
        }
        ZuneIcon.Previous, ZuneIcon.Next -> {
            // A bar and a triangle pointing away from the middle; previous is next mirrored.
            val way = if (icon == ZuneIcon.Next) 1f else -1f
            drawPath(
                Path().apply {
                    moveTo(c - way * r * 0.7f, c - r)
                    lineTo(c + way * r * 0.5f, c)
                    lineTo(c - way * r * 0.7f, c + r)
                    close()
                },
                color,
            )
            val w = r * 0.3f
            val barLeft = if (way > 0f) c + r * 0.55f else c - r * 0.55f - w
            drawRect(color, Offset(barLeft, c - r), Size(w, r * 2f))
        }
        ZuneIcon.FromStart -> {
            // A bar, then a play triangle: play from the very start.
            val w = r * 0.3f
            drawRect(color, Offset(c - r, c - r), Size(w, r * 2f))
            drawPath(
                Path().apply {
                    moveTo(c - r * 0.45f, c - r)
                    lineTo(c + r, c)
                    lineTo(c - r * 0.45f, c + r)
                    close()
                },
                color,
            )
        }
        ZuneIcon.JumpBack, ZuneIcon.JumpAhead -> {
            // Three quarters of a circle round the button's caption, the arrow at its top end
            // pointing the way the jump goes; back is ahead mirrored.
            val way = if (icon == ZuneIcon.JumpAhead) 1f else -1f
            val radius = r * 1.25f
            drawArc(
                color,
                startAngle = if (way > 0f) 0f else 180f,
                sweepAngle = 270f * way,
                useCenter = false,
                topLeft = Offset(c - radius, c - radius),
                size = Size(radius * 2f, radius * 2f),
                style = line,
            )
            val tip = Offset(c, c - radius)
            val wing = r * 0.4f
            drawLine(color, tip, Offset(c - way * wing, c - radius - wing), line.width, StrokeCap.Round)
            drawLine(color, tip, Offset(c - way * wing, c - radius + wing), line.width, StrokeCap.Round)
        }
        ZuneIcon.Install -> {
            // An arrow down onto a line: put it on the phone.
            drawLine(color, Offset(c, c - r), Offset(c, c + r * 0.5f), line.width, StrokeCap.Round)
            drawLine(color, Offset(c, c + r * 0.5f), Offset(c - r * 0.5f, c), line.width, StrokeCap.Round)
            drawLine(color, Offset(c, c + r * 0.5f), Offset(c + r * 0.5f, c), line.width, StrokeCap.Round)
            drawLine(color, Offset(c - r, c + r), Offset(c + r, c + r), line.width, StrokeCap.Round)
        }
        ZuneIcon.Open -> {
            // An arrow leaving the corner of a box, up and to the right: go into the app.
            drawLine(color, Offset(c + r * 0.2f, c - r), Offset(c - r, c - r), line.width, StrokeCap.Round)
            drawLine(color, Offset(c - r, c - r), Offset(c - r, c + r), line.width, StrokeCap.Round)
            drawLine(color, Offset(c - r, c + r), Offset(c + r, c + r), line.width, StrokeCap.Round)
            drawLine(color, Offset(c + r, c + r), Offset(c + r, c - r * 0.2f), line.width, StrokeCap.Round)
            drawLine(color, Offset(c - r * 0.1f, c + r * 0.1f), Offset(c + r, c - r), line.width, StrokeCap.Round)
            drawLine(color, Offset(c + r, c - r), Offset(c + r * 0.45f, c - r), line.width, StrokeCap.Round)
            drawLine(color, Offset(c + r, c - r), Offset(c + r, c - r * 0.45f), line.width, StrokeCap.Round)
        }
        ZuneIcon.More -> {
            // A chevron pointing down: there is more below.
            drawLine(color, Offset(c - r, c - r * 0.35f), Offset(c, c + r * 0.45f), line.width, StrokeCap.Round)
            drawLine(color, Offset(c, c + r * 0.45f), Offset(c + r, c - r * 0.35f), line.width, StrokeCap.Round)
        }
        ZuneIcon.Send -> drawPath(
            // A paper dart pointing right, its tail notched.
            Path().apply {
                moveTo(c - r, c - r)
                lineTo(c + r, c)
                lineTo(c - r, c + r)
                lineTo(c - r * 0.5f, c)
                close()
            },
            color,
        )
        // The rating's three looks: an outline for no rating, filled for liked, cracked down the
        // middle for disliked.
        ZuneIcon.Heart -> drawPath(heart(c, r), color, style = line)
        ZuneIcon.HeartFull -> drawPath(heart(c, r), color)
        ZuneIcon.HeartBroken -> {
            drawPath(heart(c, r), color, style = line)
            val crack = Path().apply {
                moveTo(c, c - r * 0.45f)
                lineTo(c - r * 0.25f, c)
                lineTo(c + r * 0.2f, c + r * 0.3f)
                lineTo(c, c + r * 0.9f)
            }
            drawPath(crack, color, style = line)
        }
        ZuneIcon.Repeat -> {
            val top = c - r * 0.6f
            val bottom = c + r * 0.6f
            val path = Path().apply {
                moveTo(c + r * 0.5f, top)
                lineTo(c - r * 0.6f, top)
                quadraticTo(c - r, top, c - r, c)
                quadraticTo(c - r, bottom, c - r * 0.6f, bottom)
                lineTo(c + r * 0.6f, bottom)
                quadraticTo(c + r, bottom, c + r, c)
                quadraticTo(c + r, top, c + r * 0.6f, top)
            }
            drawPath(path, color, style = line)
            drawLine(color, Offset(c + r * 0.5f, top), Offset(c + r * 0.15f, top - r * 0.35f), line.width, StrokeCap.Round)
            drawLine(color, Offset(c + r * 0.5f, top), Offset(c + r * 0.15f, top + r * 0.35f), line.width, StrokeCap.Round)
        }
    }
}

/** A heart about [r] across each way from [c], its point at the bottom. */
private fun heart(c: Float, r: Float) = Path().apply {
    moveTo(c, c + r * 0.9f)
    cubicTo(c - r * 1.6f, c - r * 0.1f, c - r * 0.8f, c - r * 1.3f, c, c - r * 0.45f)
    cubicTo(c + r * 0.8f, c - r * 1.3f, c + r * 1.6f, c - r * 0.1f, c, c + r * 0.9f)
    close()
}
