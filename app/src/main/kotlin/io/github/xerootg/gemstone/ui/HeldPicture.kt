package io.github.xerootg.gemstone.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.xerootg.gemstone.motion.HoldState

/** How strong a held picture's highlight is at full. */
internal const val HeldHighlight = 0.16f

/**
 * How lit a held picture's frame and highlight are: nothing until the hold's first stage
 * ([level]), then [startLevel] of full, building to full as the second stage ([depth]) runs.
 */
internal fun heldPictureLevel(level: Float, depth: Float, startLevel: Float): Float =
    level * (startLevel + (1f - startLevel) * depth)

/**
 * The look every held picture shares: a soft highlight over it and a thin frame around it, lit
 * by [hold]. Both stand [reach] out from the picture on every side, so with none they sit on its
 * edge; they come on at [startLevel] of full at the first stage and build to full with the
 * hold's second stage, for pictures whose hold builds on toward a menu. On a light page the
 * highlight, drawn in the dark text colour, would be a grey smudge rather than a light, so there
 * only the frame shows. Drawn, so the hold does not recompose the picture; a picture with
 * [reach] needs room around it that nothing clips.
 */
fun Modifier.heldPicture(hold: HoldState, reach: Dp = 0.dp, startLevel: Float = 1f): Modifier = composed {
    val palette = LocalPalette.current
    drawWithContent {
        drawContent()
        val level = heldPictureLevel(hold.level, hold.depth, startLevel)
        if (level <= 0f) return@drawWithContent
        val out = reach.toPx()
        val box = Size(size.width + 2f * out, size.height + 2f * out)
        if (palette.isDark) drawRect(palette.text, Offset(-out, -out), box, alpha = HeldHighlight * level)
        val w = size.width / FrameShare
        drawRect(palette.text, Offset(w / 2f - out, w / 2f - out), Size(box.width - w, box.height - w), alpha = level, style = Stroke(w))
    }
}

/** The frame's line is this many times thinner than the picture is wide. */
private const val FrameShare = 128f
