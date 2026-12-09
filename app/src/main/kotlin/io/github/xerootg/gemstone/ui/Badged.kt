package io.github.xerootg.gemstone.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * How much of a picture an app's badge covers. It sits on the lower right corner, where the
 * phone's own conversation notifications put an app's mark on a person's picture, so it reads
 * as the same thing.
 */
const val BadgeShare = 0.5f

/** A picture [size] units square with a smaller one, an app's icon, on its lower right corner. */
@Composable
fun Badged(size: Float, picture: @Composable () -> Unit, badge: (@Composable () -> Unit)?) {
    Box(Modifier.size(gemUnits(size))) {
        picture()
        if (badge != null) Box(Modifier.align(Alignment.BottomEnd)) { badge() }
    }
}
