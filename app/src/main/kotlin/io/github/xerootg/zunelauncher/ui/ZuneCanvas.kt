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
 */
@Composable
fun ZuneCanvas(
    height: Float,
    modifier: Modifier = Modifier,
    width: Float = 272f,
    alignment: Alignment = Alignment.TopCenter,
    content: @Composable BoxScope.() -> Unit,
) {
    val configuration = LocalConfiguration.current
    val typeUnit = minOf(configuration.screenWidthDp, configuration.screenHeightDp).dp / 272f
    BoxWithConstraints(modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = alignment) {
        val unit = minOf(maxWidth / width, maxHeight / height, typeUnit)
        val density = LocalDensity.current
        val shrink = unit / typeUnit
        CompositionLocalProvider(
            LocalZuneUnit provides unit,
            LocalDensity provides Density(density.density, density.fontScale * shrink),
        ) {
            Box(Modifier.size(unit * width, unit * height), content = content)
        }
    }
}
