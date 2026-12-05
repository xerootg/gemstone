package io.github.xerootg.zunelauncher.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

/**
 * A fixed layout [width] by [height] units, fitted inside the system bars. Most screens scroll
 * and only need the 272-unit width, but a fixed one (now playing) would run off a short or
 * turned screen, and the video controls are laid out on a turned canvas 480 units wide. Here
 * the unit shrinks until the whole canvas fits, the canvas stands at [alignment], and type
 * shrinks by the same share so text still fits the boxes drawn for it.
 *
 * Type is sized for a unit of the phone's narrow side over 272, which is what a unit is on an
 * upright phone, so a turned phone does not count its long side and shrink type too far.
 *
 * A screen taller than the canvas leaves height over. With [fillHeight] the canvas takes all of
 * it and tells its content how many units that is ([ZuneCanvasScope.spareHeight]), for the
 * screen to share out its own way; otherwise the canvas keeps its height and the rest is empty.
 * The unit is never made smaller to use the room: it stays bound by the width, so a tall phone
 * shows the same sizes as any other.
 */
@Composable
fun ZuneCanvas(
    height: Float,
    modifier: Modifier = Modifier,
    width: Float = 272f,
    alignment: Alignment = Alignment.TopCenter,
    fillHeight: Boolean = false,
    content: @Composable ZuneCanvasScope.() -> Unit,
) {
    val configuration = LocalConfiguration.current
    val typeUnit = minOf(configuration.screenWidthDp, configuration.screenHeightDp).dp / 272f
    BoxWithConstraints(modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = alignment) {
        val unit = minOf(maxWidth / width, maxHeight / height, typeUnit)
        val density = LocalDensity.current
        val shrink = unit / typeUnit
        val spare = if (fillHeight) (maxHeight / unit - height).coerceAtLeast(0f) else 0f
        CompositionLocalProvider(
            LocalZuneUnit provides unit,
            LocalDensity provides Density(density.density, density.fontScale * shrink),
        ) {
            Box(Modifier.size(unit * width, unit * (height + spare))) { CanvasScope(this, spare).content() }
        }
    }
}

/** What a fitted canvas's content can know besides its box: the units of height it has spare. */
interface ZuneCanvasScope : BoxScope {
    /** Units of height beyond the canvas's own, when it was asked to fill the height; else 0. */
    val spareHeight: Float
}

private class CanvasScope(box: BoxScope, override val spareHeight: Float) : ZuneCanvasScope, BoxScope by box
