package io.github.xerootg.zunelauncher.videos

import android.content.pm.ActivityInfo
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.AndroidEmbeddedExternalSurface
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.Playback
import io.github.xerootg.zunelauncher.media.PlaybackRules
import io.github.xerootg.zunelauncher.motion.LocalTransition
import io.github.xerootg.zunelauncher.motion.PauseTilt
import io.github.xerootg.zunelauncher.motion.Settle
import io.github.xerootg.zunelauncher.motion.ZuneMotion
import io.github.xerootg.zunelauncher.motion.watchHeld
import io.github.xerootg.zunelauncher.ui.LocalPalette
import kotlinx.coroutines.delay

/**
 * The video player: the picture fitted to the screen, and over it controls that a tap shows
 * and hides and that go away by themselves while a video plays. It plays through the same
 * player and media session as music. Video never plays on behind the screen: leaving the
 * player pauses it, while the launcher is stopped [Playback] keeps it paused whoever asks it to
 * play, and once the player has gone the music queue that videos replaced comes back, paused
 * where it was. All of that belongs to the videos this screen holds, which are the latest
 * started until it begins to leave: if newer ones were started after that, it leaves them alone.
 */
@Composable
fun VideoPlayerScreen(app: ZuneApp) {
    // The picture stays square to the viewer; the sensor rests while it plays.
    PauseTilt()
    val playback = app.playback
    val current by playback.current.collectAsState()
    val state by playback.state.collectAsState()
    val starting by playback.starting.collectAsState()
    val upNext by playback.upNext.collectAsState()
    val ongoing by playback.ongoing.collectAsState()
    val failed by playback.failed.collectAsState()
    val aspect by playback.videoAspect.collectAsState()
    val palette = LocalPalette.current
    val latestSession by playback.videoSession.collectAsState()
    // Read when the clean-up runs, not when it was set up, so it closes what the screen holds then.
    val session = remember { mutableIntStateOf(playback.videoSession.value) }

    val departing = LocalTransition.current.departing
    SideEffect { session.intValue = PlaybackRules.screenVideoSession(session.intValue, latestSession, departing) }
    PlayerWindow(keepScreenOn = keepsScreenOn(state), departing = departing)
    LaunchedEffect(departing) { if (departing) playback.pause() }
    LifecycleStartEffect(playback) {
        playback.setVideoInFront(true, session.intValue)
        onStopOrDispose { playback.setVideoInFront(false, session.intValue) }
    }
    DisposableEffect(playback) { onDispose { playback.closeVideo(session.intValue) } }

    var shown by remember { mutableStateOf(true) }
    // Whether the picture fills the screen, cropped, rather than fitting whole inside it.
    var filled by rememberSaveable { mutableStateOf(false) }
    // Goes up with every press on the controls, so the wait before they hide starts again.
    var touches by remember { mutableIntStateOf(0) }
    // Whether a finger is anywhere on the screen, so the controls stay while one is held.
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(shown, touches, state, held) {
        if (shown && controlsHideThemselves(state, held)) {
            delay(ControlsHideMs)
            shown = false
        }
    }
    LaunchedEffect(state, departing) { if (controlsShowThemselves(state, departing)) shown = true }
    val controls = animateFloatAsState(
        if (shown) 1f else 0f,
        tween(ZuneMotion.Overlay, easing = Settle.Standard),
        label = "controls",
    )
    // Read through a derived state, so each frame of the fade redraws the controls' layer
    // without recomposing the whole screen.
    val present by remember { derivedStateOf { shown || controls.value > 0f } }

    // The picture and its surround follow the theme like every other page; in light mode the
    // bars around a picture of another shape are the light background, not black.
    Box(Modifier.fillMaxSize().background(palette.background).pointerInput(Unit) { watchHeld { held = it } }) {
        VideoPicture(playback, aspect, filled)
        // Only reached while the controls are up: taps that miss them hide them.
        TapCatcher("hide the controls") { shown = false }
        if (present) {
            VideoControls(
                playback = playback,
                item = current,
                starting = starting,
                ongoing = ongoing,
                failed = failed,
                hasNext = upNext.isNotEmpty(),
                filled = filled,
                onZoom = { filled = !filled },
                onTouch = { touches++ },
                modifier = Modifier.graphicsLayer { alpha = controls.value },
            )
        }
        // Over the fading controls, so a tap while they go brings them back instead of pressing
        // a button that is no longer meant to be there.
        if (!shown) TapCatcher("show the controls") { shown = true }
    }
}

/** The whole screen as one silent tap target. */
@Composable
private fun TapCatcher(label: String, onTap: () -> Unit) {
    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = label, onClick = onTap))
}

/**
 * The picture, as large as fits the screen in its own proportions, centred, or when [filled] as
 * large as fills it, the overhang cropped. A texture rather than a separate window, so it turns
 * with the page when the player flips in and out.
 */
@Composable
private fun VideoPicture(playback: Playback, aspect: Float, filled: Boolean) {
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
        val grow = if (filled && maxHeight.value > 0f) fillScale(maxWidth / maxHeight, aspect) else 1f
        AndroidEmbeddedExternalSurface(
            // Until the size is known it fills the screen; the first frame brings the size.
            (if (aspect > 0f) Modifier.aspectRatio(aspect) else Modifier.fillMaxSize()).graphicsLayer {
                scaleX = grow
                scaleY = grow
            },
            // Transparent until the first frame, so nothing but the theme shows meanwhile.
            isOpaque = false,
        ) {
            onSurface { surface, _, _ ->
                playback.setVideoSurface(surface)
                surface.onDestroyed { playback.clearVideoSurface(this) }
            }
        }
    }
}

/**
 * While the player is up: the system bars hide (a swipe in from the edge shows them for a
 * moment), the phone may turn to landscape, which the controls are laid out for, and the
 * screen stays on while a video plays. Each is put back as it was as soon as the player starts
 * to leave, so the page it flips back to is already the right way up and has its bars.
 */
@Composable
private fun PlayerWindow(keepScreenOn: Boolean, departing: Boolean) {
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
        // Follows the owner's rotation lock: turning the phone turns the player only when the
        // system would turn anything else.
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        onDispose {
            bars.show(WindowInsetsCompat.Type.systemBars())
            bars.systemBarsBehavior = behavior
            activity.requestedOrientation = orientation
        }
    }
    DisposableEffect(view, keepScreenOn) {
        view.keepScreenOn = keepScreenOn
        onDispose { view.keepScreenOn = false }
    }
}
