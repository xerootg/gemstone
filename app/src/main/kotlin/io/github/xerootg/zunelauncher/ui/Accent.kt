package io.github.xerootg.zunelauncher.ui

import android.content.Context
import android.os.Build
import androidx.compose.ui.graphics.Color
import io.github.xerootg.zunelauncher.data.AccentSetting

/**
 * The accent Android derives from the wallpaper, in two tones: one that reads well on a dark
 * background and one that reads well on a light one.
 */
data class SystemAccent<C>(val onDark: C, val onLight: C)

/**
 * The accent colour to draw with. A setting that follows the system takes the system's tone for
 * the background in use; where there is no system accent ([system] is null, before Android 12)
 * it falls back to the fixed colour still stored with it.
 */
fun <C> resolveAccent(setting: AccentSetting, fixed: List<C>, system: SystemAccent<C>?, dark: Boolean): C {
    if (setting.followsSystem && system != null) return if (dark) system.onDark else system.onLight
    return fixed[setting.fixedIndex(fixed.size)]
}

/** Whether this phone gives a wallpaper accent at all. */
val hasSystemAccent: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/**
 * The system accent, or null before Android 12. The tones are the accent palette's 60 (on dark)
 * and 40 (on light), as bright against their background as the fixed accents are, so text and
 * marks in the accent stay readable in both themes.
 */
fun systemAccent(context: Context): SystemAccent<Color>? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    return SystemAccent(
        onDark = Color(context.getColor(android.R.color.system_accent1_400)),
        onLight = Color(context.getColor(android.R.color.system_accent1_600)),
    )
}
