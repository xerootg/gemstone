package io.github.xerootg.gemstone.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * How type is sized and placed on the 272-unit canvas. Pure numbers, so they can be checked
 * without a screen.
 *
 * The ramp in [GemType] is written in sp at twice the point size it stands for, and one point
 * is 4/3 of a canvas unit. So one sp is 2/3 of a unit, whatever the phone: type keeps its share
 * of the screen's width, as the rows and insets around it do.
 *
 * A line of type hangs from the top of its box with its baseline the face's ascent below that
 * top: the ascent the face's file states for laying out lines, read for whichever face is in use
 * ([GemFace]). Android places a face's baseline by another of its metrics, nearer the top for
 * the bundled faces, so text is never left where the layout puts it: position-placed lines are
 * moved to their baseline with [baselineAt] or [hangFrom].
 */
object TypeRule {
    /** Canvas units in one point of type. */
    const val UnitsPerPoint = 4f / 3f

    /** The units one sp of the ramp stands for: half a point. */
    const val UnitsPerSp = UnitsPerPoint / 2f

    /**
     * The font scale that makes one sp [UnitsPerSp] canvas units, for a canvas unit of [unitDp]
     * dp. The system's own font-size setting is left out on purpose: every row and position on
     * the canvas is fixed in units, and type that grew alone would run out of the boxes laid out
     * for it.
     */
    fun fontScale(unitDp: Float): Float = unitDp * UnitsPerSp

    /** An em of [sp] in canvas units. */
    fun emUnits(sp: Float): Float = sp * UnitsPerSp

    /** The baseline, in units, of a line of [sp] type in a face of [ascent] ems whose box starts [top] units down. */
    fun baselineBelow(top: Float, sp: Float, ascent: Float): Float = top + ascent * emUnits(sp)

    /**
     * Where to put a laid-out text whose own first baseline is [ownBaseline] down from its top,
     * so that baseline lands at [target]; both in pixels. Negative when the text must start
     * above the box it is placed in.
     */
    fun shift(target: Float, ownBaseline: Int): Int = (target - ownBaseline).roundToInt()
}

/**
 * Makes sp follow the canvas unit: the root of the app passes the unit of the whole screen, and
 * a fitted canvas passes its own, smaller one, so type there shrinks with its boxes.
 */
@Composable
fun ProvideGemType(unit: Dp, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDensity provides gemTypeDensity(unit), content = content)
}

/** The screen's density with sp made to follow a canvas unit of [unit]; see [ProvideGemType]. */
@Composable
fun gemTypeDensity(unit: Dp): Density = UnitDensity(LocalDensity.current.density, TypeRule.fontScale(unit.value))

/**
 * A density whose sp are always [fontScale] dp. The stock one switches to the system's
 * non-linear font curves once the scale passes about 1.03, scaling large type less than small,
 * which on a wide phone would shrink the header and names against the rows laid out for them.
 * This keeps the app's own sums with type linear (an em in pixels, a size turned into units);
 * text layout itself does not use it, which is why drawn text goes through [onCanvas].
 * Equal by value, so providing a fresh one each composition does not invalidate its readers.
 */
internal class UnitDensity(override val density: Float, override val fontScale: Float) : Density {
    override fun Dp.toSp(): TextUnit = (value / fontScale).sp

    override fun TextUnit.toDp(): Dp {
        check(isSp) { "Only sp can be converted to dp" }
        return Dp(value * fontScale)
    }

    override fun equals(other: Any?): Boolean =
        other is UnitDensity && other.density == density && other.fontScale == fontScale

    override fun hashCode(): Int = 31 * density.hashCode() + fontScale.hashCode()
}

/**
 * The [style] to hand a text so it draws at the linear sizes of [GemType]. Text is laid out with
 * the stock sp conversion whatever density the app provides (the layout keeps only its numbers),
 * and that conversion follows the system's non-linear curves above a font scale of about 1.03.
 * So each sp size is turned into the dp the linear rule wants and back into the sp that the
 * stock conversion turns into those dp. Every text that draws a ramp style goes through this,
 * except a text field: a field lays its text out at the density the app provides, whose sp are
 * already linear, so it takes the plain ramp style and correcting it again would draw it larger.
 */
@Composable
fun TextStyle.onCanvas(): TextStyle {
    val density = LocalDensity.current
    val face = LocalGemFace.current
    return remember(this, density.density, density.fontScale, face) { inFace(face).linearFor(density.density, density.fontScale).unrounded() }
}

/**
 * The [style] for a text field: the ramp style at its own sizes, as a field's sp are already
 * linear (see [onCanvas]), drawn in the faces in use with its letters placed as drawn text's are
 * ([unrounded]).
 */
@Composable
fun TextStyle.forField(): TextStyle = inFace(LocalGemFace.current).unrounded()

/**
 * This style with each letter put where the face says it goes, to a fraction of a pixel. Left
 * alone, text is laid out with every letter's width rounded to a whole pixel, so letters sit up to
 * half a pixel from their places and a line comes out a little short or long: a line of 16sp type
 * measured about one part in a hundred tight on a 1080-pixel screen. Every text that draws a ramp
 * style takes this through [onCanvas] or [forField], and so does whatever measures one, so what is
 * measured is still what is drawn. It also asks for no hinting, the bending of a letter's outline
 * to the pixel grid: the bundled faces carry none, and a supplied face that does is drawn from its
 * plain outline.
 */
internal fun TextStyle.unrounded(): TextStyle = copy(textMotion = TextMotion.Animated)

/**
 * This style with the ramp's family drawn by [face]: the one place the faces in use are put in,
 * so the ramp names one family and nothing that sets type needs to know whose faces draw it.
 */
internal fun TextStyle.inFace(face: GemFace): TextStyle =
    if (fontFamily == Selawik && face.family != Selawik) copy(fontFamily = face.family) else this

/** [onCanvas] for a lone size, such as the bounds of step-down sizing. */
@Composable
fun TextUnit.onCanvas(): TextUnit {
    val density = LocalDensity.current
    return linearFor(Density(density.density, density.fontScale))
}

/** [onCanvas] without a composition, for a layout at [density] and [fontScale]. */
internal fun TextStyle.linearFor(density: Float, fontScale: Float): TextStyle {
    val stock = Density(density, fontScale)
    return copy(
        fontSize = fontSize.linearFor(stock),
        lineHeight = lineHeight.linearFor(stock),
        letterSpacing = letterSpacing.linearFor(stock),
    )
}

/** An sp size as the sp that [stock] turns into the linear rule's dp; other units pass unchanged. */
internal fun TextUnit.linearFor(stock: Density): TextUnit =
    if (isSp) with(stock) { Dp(value * stock.fontScale).toSp() } else this

/**
 * Places a text so its first baseline is [baseline] pixels below the top of the room it is
 * given. The text is measured free of any height limit, then the reported height is held within
 * the room, so a line placed near the foot of a fixed box may draw past it rather than be pushed
 * back up. Content with no baseline stays at the top.
 */
fun Modifier.baselineAtPx(baseline: Density.() -> Float): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    val own = placeable[FirstBaseline]
    val y = if (own == AlignmentLine.Unspecified) 0 else TypeRule.shift(baseline(), own)
    layout(placeable.width, constraints.constrainHeight((y + placeable.height).coerceAtLeast(0))) {
        placeable.place(0, y)
    }
}

/** Places a text so its first baseline is [units] canvas units below the top of its room. */
fun Modifier.baselineAt(units: Float): Modifier = composed {
    val unit = gemUnits(1f)
    baselineAtPx { unit.toPx() * units }
}

/** Places a line of [style] type as if its box began [top] units down: its baseline goes the face's ascent below that. */
fun Modifier.hangFrom(top: Float, style: TextStyle): Modifier = composed {
    val unit = gemUnits(1f)
    // The em is taken by the linear rule, the size the text draws at once it goes through onCanvas.
    val em = with(LocalDensity.current) { style.fontSize.toPx() }
    val ascent = LocalGemFace.current.ascent(style.fontWeight)
    baselineAtPx { unit.toPx() * top + ascent * em }
}

/** [TypeRule.baselineBelow] for a line of [style], by the face in use that draws it. */
@Composable
fun baselineBelow(top: Float, style: TextStyle): Float =
    TypeRule.baselineBelow(top, style.fontSize.value, LocalGemFace.current.ascent(style.fontWeight))
