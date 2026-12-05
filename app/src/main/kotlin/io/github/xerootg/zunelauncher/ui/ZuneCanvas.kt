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
 * A fixed layout [height] units tall on the 272-unit canvas, fitted inside the system bars.
 * Most screens scroll and only need the width, but a fixed one (now playing) would run off a
 * short or turned screen. Here the unit shrinks until the whole canvas fits, the canvas stands
 * centred, and type shrinks by the same share so text still fits the boxes drawn for it.
 */
@Composable
fun ZuneCanvas(height: Float, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val widthUnit = LocalConfiguration.current.screenWidthDp.dp / 272f
    BoxWithConstraints(modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        val unit = minOf(maxWidth / 272f, maxHeight / height, widthUnit)
        val density = LocalDensity.current
        val shrink = unit / widthUnit
        CompositionLocalProvider(
            LocalZuneUnit provides unit,
            LocalDensity provides Density(density.density, density.fontScale * shrink),
        ) {
            Box(Modifier.size(unit * 272f, unit * height), content = content)
        }
    }
}
