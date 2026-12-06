package io.github.xerootg.zunelauncher.ui

import android.content.pm.ActivityInfo
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * While a full-screen page is up (the video player, the picture viewer): the system bars hide
 * (a swipe in from the edge shows them for a moment), the phone may turn to landscape, which
 * those pages are laid out for, and the screen stays on while [keepScreenOn] says so, as while a
 * video or a slideshow plays. Each is put back as it was as soon as the page starts to leave
 * ([departing]), so the page it flips back to is already the right way up and has its bars.
 */
@Composable
fun FullScreenWindow(keepScreenOn: Boolean, departing: Boolean) {
    val activity = LocalActivity.current
    val view = LocalView.current
    DisposableEffect(activity, departing) {
        val window = activity?.window
        if (activity == null || window == null || departing) return@DisposableEffect onDispose {}
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        val behavior = bars.systemBarsBehavior
        val orientation = activity.requestedOrientation
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        // Follows the owner's rotation lock: turning the phone turns the page only when the
        // system would turn anything else.
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        onDispose {
            bars.show(WindowInsetsCompat.Type.systemBars())
            bars.systemBarsBehavior = behavior
            activity.requestedOrientation = orientation
        }
    }
    // Only a page that turned it on turns it off: the video player opened from the viewer turns
    // it on while the viewer is still leaving, and must not have it turned off behind it.
    DisposableEffect(view, keepScreenOn) {
        if (!keepScreenOn) return@DisposableEffect onDispose {}
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}
