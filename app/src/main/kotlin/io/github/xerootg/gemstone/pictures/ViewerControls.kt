package io.github.xerootg.gemstone.pictures

import android.content.res.Configuration
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.sp
import io.github.xerootg.gemstone.motion.LocalBack
import io.github.xerootg.gemstone.motion.GemMotion
import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.RoundButton
import io.github.xerootg.gemstone.ui.RoundSpec
import io.github.xerootg.gemstone.ui.RowText
import io.github.xerootg.gemstone.ui.GemCanvas
import io.github.xerootg.gemstone.ui.GemCanvasScope
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.hangFrom
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.rememberDotted
import io.github.xerootg.gemstone.ui.waitingStem
import io.github.xerootg.gemstone.ui.waiting
import io.github.xerootg.gemstone.ui.heardAsWords

/** Where the controls stand on the canvas, in units. */
private class ViewerPlaces(val playLeft: Float, val playTop: Float, val stripLeft: Float, val stripTop: Float)

/**
 * Upright, on a canvas 272 wide and 480 tall plus [spareHeight]: play stays in the middle of the
 * whole height and the strip on the bottom edge.
 */
private fun uprightPlaces(spareHeight: Float) = ViewerPlaces(playLeft = 82f, playTop = 184f + spareHeight / 2f, stripLeft = 0f, stripTop = 430f + spareHeight)

/**
 * Turned, on a canvas 272 tall and 480 wide plus [spareWidth]: play stays in the middle of the
 * whole width; the strip keeps its place near the left, beside back rather than centred.
 */
private fun turnedPlaces(spareWidth: Float) = ViewerPlaces(playLeft = 186f + spareWidth / 2f, playTop = 80f, stripLeft = 30f, stripTop = 220f)

// The action strip along the foot, its label's place in it, and the line above it saying how a share goes.
private const val StripWidth = 272f
private const val StripHeight = 50f
private const val LabelLeft = 40f
private const val LabelTop = 18f
private const val LabelWidth = 232f
private const val LineAbove = 44f

/** The slideshow button lights a moment into the press, so a passing touch does not flash it. */
private const val PlayGlowDelay = 18

/** The back button's clipped room, and how far up and left its ring is drawn in its cell, so the corner cuts it. */
private const val BackRoom = 120f
private const val BackShiftX = -10f
private const val BackShiftY = -12f

/** The strip's label: small, in the heaviest weight. */
private val StripLabel = GemType.Strong.copy(fontSize = 24.sp, fontWeight = FontWeight.Black)

/**
 * The viewer's controls over the picture: the theme's background at 0.4 across the whole screen,
 * itself a button that hides them ([onHide]); back in the top left corner, drawn up and out so the
 * corner cuts its ring; the slideshow's play or pause in the middle; and along the foot a strip
 * with share, greyed with [shareBlocked] saying why where the picture cannot be shared. [shareLine]
 * is how a share is going, above the strip. The canvas takes the whole screen at the usual unit,
 * so on a tall or wide phone play stays in the middle and the strip on the bottom edge; turned,
 * play moves to the middle of the wider screen and the strip keeps its width.
 */
@Composable
fun ViewerControls(
    playing: Boolean,
    shareBlocked: String?,
    shareLine: String?,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onHide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val back = LocalBack.current
    val upright = LocalConfiguration.current.orientation != Configuration.ORIENTATION_LANDSCAPE
    Box(
        modifier
            .fillMaxSize()
            .background(palette.background.copy(alpha = 0.4f))
            .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "hide the controls", onClick = onHide)
            .semantics { contentDescription = "controls" },
    ) {
        val canvas: @Composable GemCanvasScope.() -> Unit = {
            val at = if (upright) uprightPlaces(spareHeight) else turnedPlaces(spareWidth)
            Box(Modifier.size(gemUnits(BackRoom)).clipToBounds()) {
                RoundButton(
                    GemIcon.Back,
                    RoundSpec.VideoBack,
                    description = "back",
                    iconOffset = DpOffset(gemUnits(BackShiftX), gemUnits(BackShiftY)),
                    onClick = back,
                )
            }
            RoundButton(
                if (playing) GemIcon.Pause else GemIcon.Play,
                RoundSpec.Slideshow,
                Modifier.offset(gemUnits(at.playLeft), gemUnits(at.playTop)),
                glowDelay = PlayGlowDelay,
                description = if (playing) "pause the slideshow" else "play a slideshow",
                onClick = onPlay,
            )
            val line = shareBlocked ?: shareLine
            if (line != null) {
                // Getting a picture to share is a wait, and counts its dots as every wait does.
                val shown = if (shareBlocked == null && line == Sharing) waiting(line) else AnnotatedString(line)
                val stem = waitingStem(shown)
                GemText(
                    if (stem != null) rememberDotted(stem) else shown,
                    GemType.Note,
                    Modifier.offset(gemUnits(at.stripLeft + 9f), gemUnits(at.stripTop - LineAbove)).width(gemUnits(StripWidth - 18f)).heardAsWords(shown),
                    color = palette.text,
                    maxLines = AllLines,
                )
            }
            ShareStrip(shareBlocked == null, Modifier.offset(gemUnits(at.stripLeft), gemUnits(at.stripTop)), onShare)
        }
        if (upright) {
            GemCanvas(480f, alignment = Alignment.TopCenter, fillHeight = true, content = canvas)
        } else {
            GemCanvas(272f, width = 480f, alignment = Alignment.Center, fillWidth = true, content = canvas)
        }
    }
}

/**
 * The strip along the foot: a word alone, no icon. Pressed, a soft glow lights behind the word at
 * once and fades over eight frames once let go; a strip that cannot be used is greyed.
 */
@Composable
private fun ShareStrip(enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val glow = remember { Animatable(0f) }
    LaunchedEffect(pressed) {
        if (pressed) glow.snapTo(1f) else glow.animateTo(0f, tween(GemMotion.frames(8), easing = LinearEasing))
    }
    Box(
        modifier
            .size(gemUnits(StripWidth), gemUnits(StripHeight))
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "share this picture" },
    ) {
        RowText(
            "share",
            StripLabel,
            palette.text.copy(alpha = if (enabled) 1f else 0.4f),
            Modifier.padding(start = gemUnits(LabelLeft)).width(gemUnits(LabelWidth)).hangFrom(LabelTop, StripLabel),
            glow = glow::value,
        )
    }
}
