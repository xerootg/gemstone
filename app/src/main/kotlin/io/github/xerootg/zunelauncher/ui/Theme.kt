package io.github.xerootg.zunelauncher.ui

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import io.github.xerootg.zunelauncher.R

data class ZunePalette(
    val background: Color,
    val text: Color,
    val dim: Color,
    val faint: Color,
    val accent: Color,
    val isDark: Boolean,
)

fun zunePalette(dark: Boolean, accent: Color) = if (dark) {
    ZunePalette(Color.Black, Color.White, Color(0xFF9A9A9A), Color(0xFF3A3A3A), accent, true)
} else {
    ZunePalette(Color.White, Color.Black, Color(0xFF6A6A6A), Color(0xFFD0D0D0), accent, false)
}

val ZuneAccents = listOf(
    "magenta" to Color(0xFFF10DA2),
    "orange" to Color(0xFFF58220),
    "green" to Color(0xFF7AB800),
    "blue" to Color(0xFF1BA1E2),
    "purple" to Color(0xFF8C4FE8),
    "red" to Color(0xFFE51400),
)

val LocalPalette = staticCompositionLocalOf { zunePalette(true, ZuneAccents[0].second) }

val Selawik = FontFamily(
    Font(R.font.selawik_light, FontWeight.Light),
    Font(R.font.selawik_semilight, FontWeight.Normal),
    Font(R.font.selawik_regular, FontWeight.Medium),
    Font(R.font.selawik_semibold, FontWeight.SemiBold),
    Font(R.font.selawik_bold, FontWeight.Bold),
)

/** The fixed type ramp. Zune HD used very few sizes, and the contrast between them does the work. */
object ZuneType {
    val Giant = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Light, fontSize = 128.sp, lineHeight = 128.sp, letterSpacing = (-4).sp)
    val Menu = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Light, fontSize = 56.sp, lineHeight = 62.sp, letterSpacing = (-1).sp)
    val Title = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Light, fontSize = 34.sp, lineHeight = 40.sp)
    val Item = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Normal, fontSize = 25.sp, lineHeight = 31.sp)
    val Detail = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 19.sp)
    val Label = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 19.sp, letterSpacing = 1.sp)
}

@Composable
fun ZuneText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = LocalPalette.current.text,
    maxLines: Int = 1,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = style.copy(color = color),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}
