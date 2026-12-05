package io.github.xerootg.zunelauncher.ui

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.xerootg.zunelauncher.R

data class ZunePalette(
    val background: Color,
    val text: Color,
    val dim: Color,
    val faint: Color,
    val accent: Color,
    val isDark: Boolean,
    /** The accent for marks on a panel in the text colour, such as a menu's title. */
    val accentOnText: Color = accent,
)

fun zunePalette(dark: Boolean, accent: Color, accentOnText: Color = accent) = if (dark) {
    ZunePalette(Color.Black, Color.White, Color(0xFF9A9A9A), Color(0xFF3A3A3A), accent, true, accentOnText)
} else {
    ZunePalette(Color.White, Color.Black, Color(0xFF6A6A6A), Color(0xFFD0D0D0), accent, false, accentOnText)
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

/**
 * The fixed type ramp, in the Zune HD's proportions: the header is 3.75 times the menu word,
 * and list text is large. Sizes are about twice the device's point sizes, which keeps the
 * same share of the screen width on a phone.
 */
object ZuneType {
    val Giant = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Light, fontSize = 240.sp, lineHeight = 240.sp, letterSpacing = (-8).sp)
    val Menu = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Light, fontSize = 64.sp, lineHeight = 64.sp, letterSpacing = (-1).sp)
    val Tile = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Normal, fontSize = 42.sp, lineHeight = 46.sp)
    val Item = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Normal, fontSize = 28.sp, lineHeight = 34.sp)
    val Action = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Normal, fontSize = 22.sp, lineHeight = 28.sp)
    val Detail = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Normal, fontSize = 19.sp, lineHeight = 23.sp)
    val Sub = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 19.sp)
    val Label = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 24.sp, letterSpacing = 0.5.sp)

    // The music screens. Selawik's "regular" face is FontWeight.Medium here, and its heaviest
    // face, bold, stands in for the device's black. Every weight used maps to a bundled face
    // above, so none is synthesised.
    val Pivot = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 40.sp, lineHeight = 46.sp)
    val Title = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 38.sp)
    val Second = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 26.sp)
    val Name = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 28.sp)
    val Song = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 32.sp, lineHeight = 38.sp)
    val AlbumSong = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 36.sp, lineHeight = 42.sp)
    val Line = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 20.sp, lineHeight = 24.sp)
    val Note = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 24.sp)
    val Big = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 40.sp, lineHeight = 44.sp)

    /** Now playing's artist line: the big size in the heaviest face, lines set tight. */
    val BigHeavy = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 40.sp, lineHeight = 40.sp)

    /** The artist's name over their biography: very large and light, lines set tight. */
    val Huge = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Light, fontSize = 76.sp, lineHeight = 76.sp)

    /** An artist's biography: the size of an item page's second line, in the regular face, so a long text reads light. */
    val Biography = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 28.sp)

    /** The large number in the corner of each tile of an artist's pictures. */
    val PictureCount = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Normal, fontSize = 92.sp).tight()

    /** A long description, such as an app's. */
    val Description = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 32.sp)

    /** An artist's name on the picture of a related artist. */
    val TileName = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Normal, fontSize = 44.sp, lineHeight = 48.sp)

    /** An album's name standing in for its missing cover. */
    val BigLight = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Light, fontSize = 40.sp, lineHeight = 44.sp)

    /** An album row's name, which wraps to two tight lines. */
    val NameTight = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 26.sp)
    val Tiny = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 8.sp, lineHeight = 9.sp)
    val Badge = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 18.sp)
    val UpNext = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 17.sp)

    // The messaging pages: a message's text, and what the owner types.
    val Message = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 32.sp)
    val Entry = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 26.sp, lineHeight = 32.sp)

    // The marketplace: its landing words, a status line under a toolbar, and the artist on a
    // song's page.
    val StoreWord = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 72.sp).tight()
    val Status = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 28.sp)
    val StoreArtist = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 36.sp).tight()

    // The settings pages. Row names and the dimmed lines take one size; information pages put
    // their main facts larger and bold, and paragraphs smaller.
    val Setting = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 32.sp).tight()
    val SettingLine = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.SemiBold, fontSize = 32.sp).tight()
    val InfoMain = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 36.sp).tight()
    val InfoBody = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 32.sp)

    /** A letter marker's letter; each kind of marker sets its own size. */
    val Marker = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 44.sp).tight()

    // The video player's controls, placed by position on a fitted canvas, so set tight.
    val PlayerTitle = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 24.sp).tight()
    val PlayerLine = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 24.sp).tight()
    val PlayerTime = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 22.sp).tight()

    // Now playing's transport overlay: the song, its artist, the times and the volume.
    val TransportSong = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 36.sp).tight()
    val TransportArtist = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 24.sp).tight()
    val TransportTime = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 32.sp).tight()
    val TransportVolume = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Light, fontSize = 128.sp).tight()
    val TransportCaption = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 16.sp).tight()
}

/**
 * The style with each line exactly as tall as the type, for text a fitted canvas places by
 * position, so a line takes the room the layout gives it and no more. The face's own line is
 * about a fifth taller than its size, most of it room above the tallest letters for accents;
 * the cut is taken there, so the line's top is the top of the tall letters and its bottom is
 * the bottom of the descenders. Trim is left off on purpose: with a line shorter than the
 * face, trimming would put the face's full height back on the first and last lines.
 */
fun TextStyle.tight(): TextStyle = copy(
    lineHeight = fontSize,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Top, LineHeightStyle.Trim.None),
    platformStyle = PlatformTextStyle(includeFontPadding = false),
)

/** The size of one canvas unit where a screen has fitted its canvas into the room it has; see ZuneCanvas. */
val LocalZuneUnit = staticCompositionLocalOf<Dp?> { null }

/**
 * Canvas units as dp: the Zune HD canvas is 272 units wide, whatever the screen. Inside a
 * fitted canvas a unit can be smaller, so a fixed layout fits a short or turned screen.
 */
@Composable
fun zuneUnits(count: Float): Dp =
    LocalZuneUnit.current?.let { it * count } ?: (LocalConfiguration.current.screenWidthDp * count / 272f).dp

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

/** Styled text, whose spans may set their own colours over [color]. */
@Composable
fun ZuneText(
    text: AnnotatedString,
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
