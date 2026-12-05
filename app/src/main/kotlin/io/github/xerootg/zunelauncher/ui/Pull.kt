package io.github.xerootg.zunelauncher.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp

/**
 * Calls [onPull] once when a finger drags a list down past its top by a short distance, for
 * `Modifier.nestedScroll` around the list. It hears only what the list left over, so a drag
 * that is still scrolling the list back up does not count; letting go starts the count again.
 */
@Composable
fun rememberPullDown(onPull: () -> Unit): NestedScrollConnection {
    val threshold = with(LocalDensity.current) { 90.dp.toPx() }
    val latest by rememberUpdatedState(onPull)
    return remember(threshold) {
        object : NestedScrollConnection {
            var pulled = 0f
            var fired = false

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    pulled += available.y
                    if (!fired && pulled > threshold) {
                        fired = true
                        latest()
                    }
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                pulled = 0f
                fired = false
                return Velocity.Zero
            }
        }
    }
}
