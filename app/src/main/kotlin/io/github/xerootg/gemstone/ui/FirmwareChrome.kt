package io.github.xerootg.gemstone.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap

/**
 * Optional soft glow and highlight textures extracted from a user-supplied Zune HD firmware's
 * `NK.bin → skin_default.gem`. Each is white-on-transparent RGBA and tinted to the active palette
 * at draw time; when null, every surface falls back to its built-in Compose drawing.
 */
class FirmwareChrome(
    val timelineGlow: ImageBitmap? = null,
    val starHalo: ImageBitmap? = null,
    val photoHighlight: ImageBitmap? = null,
) {
    /** How many firmware glow textures are loaded. */
    val count: Int get() = listOfNotNull(timelineGlow, starHalo, photoHighlight).size

    companion object {
        val None = FirmwareChrome()
    }
}

/** The firmware glow textures currently in use; [FirmwareChrome.None] when none are imported or bundled Selawik is chosen. */
val LocalFirmwareChrome = staticCompositionLocalOf { FirmwareChrome.None }
