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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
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
 * because the ring is drawn inside the same box around them. Each glyph is one path of outlines
 * that never cross or overlap ([Glyphs]), filled once, so [color]'s alpha falls on the finished
 * icon as a single layer and no part of it shows brighter than another.
 */
fun DrawScope.drawIcon(icon: ZuneIcon, color: Color, box: Float) {
    val c = box / 2f
    val r = box * 0.17f
    val path = Path().apply {
        fillType = PathFillType.EvenOdd
        for (outline in Glyphs.of(icon).outlines) {
            outline.forEachIndexed { i, p ->
                if (i == 0) moveTo(c + p.x * r, c + p.y * r) else lineTo(c + p.x * r, c + p.y * r)
            }
            close()
        }
    }
    drawPath(path, color)
}
