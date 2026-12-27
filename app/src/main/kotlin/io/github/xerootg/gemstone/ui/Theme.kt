package io.github.xerootg.gemstone.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.xerootg.gemstone.R
import io.github.xerootg.gemstone.motion.GemRelease
import kotlin.math.max
import kotlin.math.min

data class GemPalette(
    val background: Color,
    val text: Color,
    val dim: Color,
    val faint: Color,
    /**
     * The accent, for edge lines, fills and the press highlight. Never for the words of a list: chosen
     * state shows by brightness (see Choice.kt), and a row's title takes only a [TitleTone].
     */
    val accent: Color,
    val isDark: Boolean,
    /**
     * The accent as it reads on the text colour, for the one mark it makes there: the top-edge line
     * of a light panel. Never for words: the panel's text is in its own ink, the background colour.
     */
    val panelLine: Color = accent,
)

fun gemPalette(dark: Boolean, accent: Color, panelLine: Color = accent) = if (dark) {
    GemPalette(Color.Black, Color.White, Color(0xFF9A9A9A), Color(0xFF3A3A3A), accent, true, panelLine)
} else {
    GemPalette(Color.White, Color.Black, Color(0xFF6A6A6A), Color(0xFFD0D0D0), accent, false, panelLine)
}

val GemAccents = listOf(
    "magenta" to Color(0xFFF10DA2),
    "orange" to Color(0xFFF58220),
    "green" to Color(0xFF7AB800),
    "blue" to Color(0xFF1BA1E2),
    "purple" to Color(0xFF8C4FE8),
    "red" to Color(0xFFE51400),
)

val LocalPalette = staticCompositionLocalOf { gemPalette(true, GemAccents[0].second) }

/**
 * The ink that sits on an accent fill, such as an initial on a tile or a label on the call
 * bar: whichever of the palette's two neutrals (background and text) contrasts harder
 * against the accent itself. The ink is chosen by the accent, never by the theme — the same
 * accent carries the same ink in dark and light. With the six accents this lands dark ink
 * on magenta, orange, green and blue, and light ink on purple and red.
 */
fun GemPalette.onAccent(): Color {
    val fill = accent.luminance() + 0.05f
    val toBackground = max(fill, background.luminance() + 0.05f) / min(fill, background.luminance() + 0.05f)
    val toText = max(fill, text.luminance() + 0.05f) / min(fill, text.luminance() + 0.05f)
    return if (toBackground >= toText) background else text
}

/** The ramp's one family, the bundled typeface. Where the owner has chosen their own fonts, those draw in its place (see inFace). */
val Selawik = FontFamily(
    Font(R.font.selawik_light, FontWeight.Light),
    Font(R.font.selawik_semilight, FontWeight.Normal),
    Font(R.font.selawik_regular, FontWeight.Medium),
    Font(R.font.selawik_semibold, FontWeight.SemiBold),
    Font(R.font.selawik_bold, FontWeight.Bold),
    // There is no black face: the bold one is drawn heavier instead (see GemText).
    Font(R.font.selawik_bold, FontWeight.Black),
)

/**
 * Asks for the drop shadow that keeps type apart from a picture behind it. The shadow itself
 * is drawn by [GemText] and RowText, which size it in canvas units and take its colour from
 * the palette; anywhere else this marker draws nothing.
 */
val Shaded = Shadow(Color.Transparent, Offset(ShadeOffset, ShadeOffset), ShadeBlur)

// The shadow's offset and blur, in units.
private const val ShadeOffset = 0.5f
private const val ShadeBlur = 1.5f

/**
 * The fixed type ramp, in the Zune HD's proportions: the header is 3.75 times the menu word,
 * and list text is large. Sizes are written in sp at twice the point size they stand for;
 * [TypeRule] makes one sp two thirds of a canvas unit, so type keeps the same share of the
 * screen's width on any phone. Text placed by position is placed by its baseline (see [hangFrom]).
 * All six faces are used across the ramp: light for giant display words, semilight for navigation
 * words and tiles, regular for list rows, settings and body copy, and semibold, bold and black
 * for emphasis and anchors.
 */
object GemType {
    /**
     * The giant header: a 120-point word standing 64 units in front of the page, so it shows
     * that much larger (the size is set here rather than scaled while drawing).
     */
    val Giant = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Light, fontSize = 256.sp, lineHeight = 256.sp)
    val Menu = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Normal, fontSize = 64.sp, lineHeight = 64.sp)

    /** A heading of home's quick list: larger than a menu word, and dimmed. */
    val QuickHeading = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Normal, fontSize = 70.sp, lineHeight = 93.sp)

    /** The small dim line under a menu word. */
    val MenuLine = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp)

    /** A list row's name, and the detail under it. */
    val Item = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 32.sp, lineHeight = 42.sp)
    val Detail = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 29.sp)

    val Action = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 28.sp)
    val Sub = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 19.sp)

    /** A context menu's title, and its entries in the heaviest weight. */
    val MenuTitle = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 28.sp, lineHeight = 37.sp)
    val MenuEntry = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Black, fontSize = 22.sp, lineHeight = 29.sp)

    // The music screens. Every weight maps to its own face slot in FaceSlot; when a dedicated
    // black face is absent, TypeText draws bold heavier instead.
    // Styles that may sit over a picture carry the [Shaded] drop shadow.

    /** A section strip's names: set slightly larger, as they stand a little in front of the page. */
    val Pivot = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Normal, fontSize = 42.sp, lineHeight = 56.sp)
    val Title = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 38.sp, shadow = Shaded)
    val Second = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 37.sp, shadow = Shaded)

    /** A short bold line: a wide button's label, an artist's name on their picture. */
    val Strong = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 26.sp)
    val Name = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Black, fontSize = 26.sp, lineHeight = 28.sp, shadow = Shaded)
    val Song = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 32.sp, lineHeight = 38.sp)
    val AlbumSong = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 36.sp, lineHeight = 42.sp)
    val Line = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 20.sp, lineHeight = 24.sp, shadow = Shaded)
    val Note = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 24.sp)

    /** A small heading over a list, and the small line under a section strip. */
    val Heading = Note.copy(fontWeight = FontWeight.Black, shadow = Shaded)
    val Big = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Normal, fontSize = 40.sp, lineHeight = 44.sp)

    /** Now playing's artist line: the big size in the heaviest weight, lines set tight. */
    val BigHeavy = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Black, fontSize = 40.sp, lineHeight = 40.sp, shadow = Shaded)

    /** The artist's name over their biography: very large and light, lines set tight. */
    val Huge = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Light, fontSize = 76.sp, lineHeight = 76.sp)

    /** An artist's biography: the size of an item page's second line, readable in regular weight. */
    val Biography = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 28.sp)

    /** The large number in the corner of each tile of an artist's pictures. */
    val PictureCount = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Normal, fontSize = 92.sp, lineHeight = 92.sp)

    /** A long description, such as an app's. */
    val Description = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 32.sp)

    /** An artist's name on the picture of a related artist. */
    val TileName = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Normal, fontSize = 44.sp, lineHeight = 48.sp)

    /** An album's name standing in for its missing cover, lines set tight. */
    val BigLight = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Light, fontSize = 40.sp, lineHeight = 34.sp)

    /** An album row's name, which wraps to two tight lines. */
    val NameTight = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Black, fontSize = 26.sp, lineHeight = 24.sp, shadow = Shaded)

    /** The song names under an album row: a texture more than text, so its lines are loose. */
    val Tiny = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 8.sp, lineHeight = 15.sp)
    val Badge = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 18.sp)
    val UpNext = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 17.sp)

    /** A section's title set a size below an item page's title: a genre's page, a picture folder's. */
    val SmallTitle = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 38.sp, shadow = Shaded)

    /** A small label over a control strip, in the heaviest weight: the picture viewer's strip labels. */
    val Label = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Black, fontSize = 24.sp, lineHeight = 26.sp)

    /** A song's place in the queue, beside its name in the song list: the size that lines it up with the name. */
    val TrackNumber = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 28.sp, lineHeight = 33.sp)

    // The messaging pages: a message's text, and what the owner types.
    val Message = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 32.sp)
    val Entry = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 26.sp, lineHeight = 32.sp)

    // The marketplace: its landing words and search box, a status line under a toolbar, and the
    // artist on a song's page.
    val StoreWord = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Light, fontSize = 72.sp, lineHeight = 72.sp)

    /** The word in the marketplace's search box, on a line that makes the box 40 units tall. */
    val StoreSearch = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 32.sp, lineHeight = 36.sp)
    val Status = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 28.sp)
    val StoreArtist = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 36.sp, lineHeight = 36.sp)

    // The settings pages. Row names ([Setting]) and body/detail copy ([InfoBody]) take regular
    // weight so details never read heavier than the row name above them; [SettingLine] carries
    // semibold emphasis for inline status rows, and [InfoMain] puts main facts larger and bold.
    val Setting = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 28.sp, lineHeight = 28.sp)
    val SettingLine = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 28.sp)
    val InfoMain = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 36.sp, lineHeight = 36.sp)
    val InfoBody = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 26.sp, lineHeight = 32.sp)

    /** A letter marker's letter; each kind of marker sets its own size. */
    val Marker = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Normal, fontSize = 44.sp, lineHeight = 44.sp)

    // The video player's controls, placed by position on a fitted canvas, lines set tight, over
    // the picture.
    val PlayerTitle = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Black, fontSize = 24.sp, lineHeight = 24.sp, shadow = Shaded)
    val PlayerLine = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 24.sp, lineHeight = 24.sp, shadow = Shaded)
    val PlayerTime = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 22.sp, shadow = Shaded)

    // Now playing's transport overlay: the song, its artist, the times and the volume.
    val TransportSong = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 36.sp, lineHeight = 36.sp)
    val TransportArtist = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Black, fontSize = 24.sp, lineHeight = 24.sp)
    val TransportTime = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Medium, fontSize = 32.sp, lineHeight = 32.sp)
    val TransportVolume = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Light, fontSize = 128.sp, lineHeight = 128.sp)
    val TransportCaption = TextStyle(fontFamily = Selawik, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 16.sp)
}

/** The size of one canvas unit where a screen has fitted its canvas into the room it has; see GemCanvas. */
val LocalGemUnit = staticCompositionLocalOf<Dp?> { null }

/**
 * Canvas units as dp: the Zune HD canvas is 272 units across the phone held upright, whatever
 * the screen. The unit is the narrow side over 272 ([uprightUnit]), so a turned phone keeps the
 * sizes it shows upright and gains room, rather than counting its long side and growing
 * everything past the screen. Inside a fitted canvas a unit can be smaller, so a fixed layout
 * fits a short or turned screen.
 */
@Composable
fun gemUnits(count: Float): Dp = (LocalGemUnit.current ?: uprightUnit()) * count

/** How fast a let-go drag must move to carry on to the next item, in pixels a second. */
@Composable
fun gemFlingSpeed(): Float = with(LocalDensity.current) { gemUnits(GemRelease.FlingUnits).toPx() }

/**
 * One run of text in the launcher's look. Text that does not fit is cut at the edge of its
 * room, never ended with an ellipsis; with more than one line allowed it wraps first. Names
 * and titles keep to their lines and are cut; reasons, statuses and other explanations pass
 * [AllLines], since a sentence cut short reads as complete.
 */
@Composable
fun GemText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = LocalPalette.current.text,
    maxLines: Int = 1,
) {
    TypeText(text, style.copy(color = color), modifier, maxLines)
}

/** As many lines as the text needs, for lines that must be read whole. */
const val AllLines = Int.MAX_VALUE

/**
 * Draws [text] in [style], as every run of text in the launcher is drawn: the [Shaded] marker
 * becomes a real shadow, and when the active [GemFace] has no dedicated black face
 * ([GemFace.hasBlack] is false), the black weight is the bold face with its outline stroked a
 * little wider, a clear step heavier than bold. The stroke is a second copy over the first, laid
 * out the same, so the text still has one baseline to be placed by. When [GemFace.hasBlack] is
 * true, the black face is drawn directly without stroking.
 */
@Composable
fun TypeText(text: String, style: TextStyle, modifier: Modifier = Modifier, maxLines: Int = 1) {
    TypeRun(style, modifier) { drawn, shown ->
        BasicText(text, drawn, shown, maxLines = maxLines, softWrap = maxLines > 1, overflow = TextOverflow.Clip)
    }
}

/**
 * [TypeText] for styled text, whose spans may set their own colours over the style's. [overflow]
 * says how text past its last line ends; a screen reader hears it whole either way.
 */
@Composable
fun TypeText(text: AnnotatedString, style: TextStyle, modifier: Modifier = Modifier, maxLines: Int = 1, overflow: TextOverflow = TextOverflow.Clip) {
    TypeRun(style, modifier) { drawn, shown ->
        BasicText(text, drawn, shown, maxLines = maxLines, softWrap = maxLines > 1, overflow = overflow)
    }
}

/** The one route both kinds of text take: [draw] lays the text out with the style it is given. */
@Composable
private fun TypeRun(style: TextStyle, modifier: Modifier, draw: @Composable (Modifier, TextStyle) -> Unit) {
    // The stroke is sized from the ramp's own size, the one the text draws at through onCanvas.
    val stroke = with(LocalDensity.current) { style.fontSize.toPx() * BlackStroke }
    val face = LocalGemFace.current
    val shown = (if (style.shadow == Shaded) style.copy(shadow = shade(LocalPalette.current)) else style).onCanvas()
    if (shown.fontWeight != FontWeight.Black || face.hasBlack) {
        draw(modifier, shown)
        return
    }
    // The two copies overlap, so they are drawn opaque and faded together; faded one by one, the
    // overlap would show as a brighter outline.
    val colour = shown.color
    val opaque = if (colour.isSpecified) shown.copy(color = colour.copy(alpha = 1f)) else shown
    val fade = if (colour.isSpecified) colour.alpha else 1f
    Box(modifier.graphicsLayer { alpha = fade }) {
        draw(Modifier, opaque)
        // Only drawn weight: the filled copy is the one a screen reader hears.
        draw(Modifier.clearAndSetSemantics {}, opaque.copy(shadow = null, drawStyle = Stroke(width = stroke, join = StrokeJoin.Round)))
    }
}

/** How much wider than the bold face's outline the black weight's strokes are, in ems. */
private const val BlackStroke = 0.03f

/** The drop shadow under shaded type: half the page's own colour, sized in units. */
@Composable
private fun shade(palette: GemPalette): Shadow {
    val unit = with(LocalDensity.current) { gemUnits(1f).toPx() }
    return Shadow(palette.background.copy(alpha = 0.5f), Offset(ShadeOffset * unit, ShadeOffset * unit), ShadeBlur * unit)
}

/** [GemText] for styled text, whose spans may set their own colours over [color]. */
@Composable
fun GemText(
    text: AnnotatedString,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = LocalPalette.current.text,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    TypeText(text, style.copy(color = color), modifier, maxLines, overflow)
}
