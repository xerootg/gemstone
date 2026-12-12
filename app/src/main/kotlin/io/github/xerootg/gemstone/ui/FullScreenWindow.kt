package io.github.xerootg.gemstone.ui

import android.content.pm.ActivityInfo
import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.WeakHashMap

/**
 * While a full-screen page is up (the video player, the picture viewer): the system bars hide
 * (a swipe in from the edge shows them for a moment), the phone may turn to landscape, which
 * those pages are laid out for, and the screen stays on while [keepScreenOn] says so, as while a
 * video or a slideshow plays. A turn changes the window at once, with no system animation, and the
 * page turns its own picture into place (see [rememberDisplayTurn]). The bars and the way up are
 * put back as soon as the page starts to leave ([departing]), so the page it
 * flips back to is already the right way up and has its bars; the turn without a system animation
 * lasts until the page is gone.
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
    // A cut rather than seamless: where the system cannot turn a window seamlessly, as into or out
    // of upside down, it falls back to its slow cross-fade, never to a cut. It stays until the page
    // is gone, not just leaving, so a page that leaves turned and swings back upright as the way
    // up is put back turns once, by its own turn, with no system animation over it.
    DisposableEffect(activity) {
        val window = activity?.window ?: return@DisposableEffect onDispose {}
        holdCut(window)
        onDispose { releaseCut(window) }
    }
    // Only a page that turned it on turns it off: the video player opened from the viewer turns
    // it on while the viewer is still leaving, and must not have it turned off behind it.
    DisposableEffect(view, keepScreenOn) {
        if (!keepScreenOn) return@DisposableEffect onDispose {}
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

/**
 * The full-screen pages up in each window and the turn animation it had before the first of them.
 * The video player opened from the viewer comes up while the viewer is still leaving, so the two
 * overlap: the cut goes on with the first and the window's own animation comes back only with the
 * last, whichever order they go in. Touched on the main thread only.
 */
private class CutHold(val before: Int) {
    var pages = 0
}

private val cutHolds = WeakHashMap<Window, CutHold>()

internal fun holdCut(window: Window) {
    val hold = cutHolds.getOrPut(window) { CutHold(window.attributes.rotationAnimation) }
    if (hold.pages++ == 0) window.attributes = window.attributes.apply { rotationAnimation = WindowManager.LayoutParams.ROTATION_ANIMATION_JUMPCUT }
}

internal fun releaseCut(window: Window) {
    val hold = cutHolds[window] ?: return
    if (--hold.pages > 0) return
    cutHolds.remove(window)
    window.attributes = window.attributes.apply { rotationAnimation = hold.before }
}
