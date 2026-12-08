package io.github.xerootg.gemstone.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect

/**
 * How many times the launcher has come back to the front since this was first shown: 0 at
 * first. Work keyed on it runs when the screen appears and again on each return, and not twice
 * at the start, as it would counting the resume that comes with first showing.
 */
@Composable
fun rememberReturns(): Int {
    var returns by remember { mutableIntStateOf(0) }
    // Not state: only the next resume reads it.
    val first = remember { booleanArrayOf(true) }
    LifecycleResumeEffect(Unit) {
        if (first[0]) first[0] = false else returns++
        onPauseOrDispose { }
    }
    return returns
}
