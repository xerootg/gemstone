package io.github.xerootg.gemstone

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.core.view.WindowCompat
import io.github.xerootg.gemstone.data.SettingValues
import io.github.xerootg.gemstone.motion.GemOverscrollFactory
import io.github.xerootg.gemstone.motion.LocalAnimationsRemoved
import io.github.xerootg.gemstone.motion.LocalTilt
import io.github.xerootg.gemstone.motion.gemCard
import io.github.xerootg.gemstone.music.LocalArtwork
import io.github.xerootg.gemstone.ui.GemAccents
import io.github.xerootg.gemstone.ui.GemOverlays
import io.github.xerootg.gemstone.ui.LocalFirmwareChrome
import io.github.xerootg.gemstone.ui.LocalGemFace
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.OverlayState
import io.github.xerootg.gemstone.ui.gemPalette
import io.github.xerootg.gemstone.ui.gemTypeDensity
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.resolveAccent
import io.github.xerootg.gemstone.ui.systemAccent

/**
 * The launcher's look around any window of it: the owner's theme and accent, their fonts, the
 * tilt, the overscroll and the type size, with menus and sheets over the page. The launcher and
 * each app of its own (the calculator) draw their pages inside one, so they look and move alike.
 * [locals] are provided alongside, for what only one window has, such as how it goes back.
 */
@Composable
fun GemShell(
    app: GemApp,
    overlay: OverlayState,
    applyBars: (Boolean, Int) -> Unit,
    vararg locals: ProvidedValue<*>,
    page: @Composable () -> Unit,
) {
    val prefs = app.prefs
    val dark = when (prefs.theme) {
        SettingValues.THEME_DARK -> true
        SettingValues.THEME_LIGHT -> false
        else -> isSystemInDarkTheme()
    }
    // Read again when the configuration changes, as it does when the wallpaper's colours do.
    val context = LocalContext.current
    val system = remember(LocalConfiguration.current) { systemAccent(context) }
    val fixedAccents = remember { GemAccents.map { it.second } }
    // The menu panel is in the text colour, so its accent takes the tone for the other background.
    val palette = gemPalette(
        dark,
        resolveAccent(prefs.accent, fixedAccents, system, dark),
        resolveAccent(prefs.accent, fixedAccents, system, !dark),
    )
    SideEffect { applyBars(dark, palette.background.toArgb()) }
    val face = app.ownFonts.faceFor(prefs.ownFonts)
    val chrome = app.ownFonts.chromeFor(prefs.ownFonts)
    LaunchedEffect(prefs.tilt) { app.tilt.wanted = prefs.tilt }
    // Chosen while the launcher runs, the owner's fonts are read then; a second read returns at once.
    LaunchedEffect(prefs.ownFonts) { if (prefs.ownFonts) app.ownFonts.load() }

    CompositionLocalProvider(
        LocalPalette provides palette,
        LocalGemFace provides face,
        LocalFirmwareChrome provides chrome,
        LocalOverlay provides overlay,
        LocalArtwork provides app.artwork,
        LocalTilt provides app.tilt.state,
        LocalAnimationsRemoved provides app.tilt.animationsRemoved,
        // Every list, grid and pager slides past its ends as one sheet rather than stretching.
        LocalOverscrollFactory provides GemOverscrollFactory(),
        // Type follows the canvas unit, not the system's font-size setting.
        LocalDensity provides gemTypeDensity(gemUnits(1f)),
        *locals,
    ) {
        // The background stays square to the viewer; every screen and the menu over them turn
        // together as one card, the video player's included until a swing it starts on settles.
        Box(Modifier.fillMaxSize().background(palette.background)) {
            Box(Modifier.fillMaxSize().gemCard()) {
                // While a menu, picker or question is open neither a screen reader nor the keyboard
                // can reach the screen under it, so a question cannot be passed by a row behind it.
                GemOverlays(overlay) { page() }
            }
        }
    }
}

/** The longest the first frame waits for the owner's fonts. */
private const val MAX_FIRST_FRAME_WAIT_MS = 500L

/**
 * Holds back drawing the window until [ready], or [MAX_FIRST_FRAME_WAIT_MS] at the most, so a
 * slow phone shows the bundled typeface rather than nothing. Declining a draw schedules the
 * next frame, which asks again.
 */
fun Activity.holdFirstFrameUntil(ready: () -> Boolean) {
    val content = findViewById<View>(android.R.id.content)
    val start = SystemClock.uptimeMillis()
    content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
        override fun onPreDraw(): Boolean {
            if (!ready() && SystemClock.uptimeMillis() - start < MAX_FIRST_FRAME_WAIT_MS) return false
            content.viewTreeObserver.removeOnPreDrawListener(this)
            return true
        }
    })
}

/** Gives the window the page's background and bars whose icons read on it; see [GemShell]. */
fun Activity.applyGemBars(dark: Boolean, background: Int) {
    window.setBackgroundDrawable(ColorDrawable(background))
    WindowCompat.getInsetsController(window, window.decorView).apply {
        isAppearanceLightStatusBars = !dark
        isAppearanceLightNavigationBars = !dark
    }
}
