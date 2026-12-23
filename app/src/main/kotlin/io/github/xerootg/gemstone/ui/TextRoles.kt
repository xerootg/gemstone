package io.github.xerootg.gemstone.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import io.github.xerootg.gemstone.motion.GemMotion
import io.github.xerootg.gemstone.motion.LocalAnimationsRemoved
import kotlinx.coroutines.delay

/*
 * The lines of words that are not rows, as a closed set of roles. Each role owns its type, its
 * colour, its margin and the room around it, so a screen says what a line is for and never picks
 * a style for it:
 *
 * - [Heading] names a group: a short line in the heaviest weight, dimmed, with a larger gap
 *   before it than between the rows it names.
 * - [Explain] says what something does, why it cannot be used, or what to do next: the body type,
 *   semibold and dimmed, on as many lines as it needs. Over a fixed layout's buttons, where there
 *   is no list to hold it, the same voice is a [ReasonLine].
 * - [Status] stands where content would be when there is none: nothing to list, still loading,
 *   or failed. One small bold voice for all three; while it waits its dots count.
 * - [busyLabel] is a button's label while what it started is under way, its dots counting too.
 *
 * A waiting line is marked as one where it is made, with [waiting]: [Status], [Explain], a row's
 * second line and a busy label count its dots instead of showing a still ellipsis. Nothing is
 * taken to be waiting from its words alone, so a name, a message or an address that happens to
 * end in an ellipsis draws exactly as written.
 */

/** The ellipsis a waiting line is written with wherever it is shown as plain text. */
const val Waiting = "…"

/** The annotation that marks a line as waiting; its item is the line's words without the ellipsis. */
private const val WaitingTag = "waiting"

/** The most dots a waiting line shows before starting over. */
const val MostDots = 3

/** Frames a busy [Status] holds back before it shows, and between one dot and the next. */
const val DotsHoldBack = 15
const val DotStep = 20

/** The gap a heading leaves above its line at the top of a list, in units. */
const val HeadingGap = 16f

/** The larger gap before a heading that follows another group on the same page, in units. */
const val GroupGap = 24f

/** The room a heading keeps from the top of its line's box to whatever follows it, in units. */
const val HeadingBelow = 22f

/** The height of a heading's block right under a toolbar on an item page: the toolbar's own gap. */
const val ToolbarGapRoom = 29f

/** The height of a heading's block over song rows, which are shorter. */
const val SongHeadingRoom = 34f

/** The room an explanation in a form keeps above and below itself, in units. */
const val FormGap = 8f

/** How bright headings and explanations are, against the text colour. */
const val Dimmed = 0.6f

/**
 * How bright a metadata line under a dimmed one is: the quietest voice the hierarchy speaks in —
 * a timestamp under a sender's name, the small line under a menu word, a disabled strip label.
 * Quieter than [Dimmed], and the last step before content is merely faded by motion.
 */
const val Quieter = 0.4f

/** How far in a status line starts, and how far down it hangs from where it stands, in units. */
internal const val StatusInset = 9f
private const val StatusTop = 16f

/** The status line's type: small and bold, its wrapped lines kept close. */
internal val StatusType = GemType.Note.copy(lineHeight = 21.sp)

/** The reason line's type: the explanation's semibold at a small line's size, shaded for a picture behind it. */
internal val ReasonType = GemType.MenuLine.copy(shadow = Shaded)

/**
 * A heading over a group: a block [room] units tall, heard as a heading, with the line hanging
 * [gap] down in it, 8 in. At the top of a list the gap is the list's own [HeadingGap]; after
 * another group on the same page it is the larger [GroupGap]. Right under a toolbar an item page
 * passes [ToolbarGapRoom], so the heading fills the toolbar's gap and the list starts where it
 * would without it. A name too long for one line, such as a server's, wraps and the block grows.
 */
@Composable
fun Heading(text: String, modifier: Modifier = Modifier, gap: Float = HeadingGap, room: Float = gap + HeadingBelow) {
    val block = gemUnits(room)
    Box(
        modifier
            .fillMaxWidth()
            // One node with its words, so heading navigation lands on the words themselves.
            .semantics(mergeDescendants = true) { heading() }
            // [room] tall for one line, and a line taller for each line more.
            .layout { measurable, constraints ->
                val placed = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                val first = placed[FirstBaseline]
                val last = placed[LastBaseline]
                val more = if (first == AlignmentLine.Unspecified || last == AlignmentLine.Unspecified) 0 else last - first
                layout(placed.width, block.roundToPx() + more) { placed.place(0, 0) }
            },
    ) {
        RowText(
            text,
            GemType.Heading,
            LocalPalette.current.text.copy(alpha = Dimmed),
            Modifier.padding(start = gemUnits(8f), end = gemUnits(8f)).hangFrom(gap, GemType.Heading),
            maxLines = AllLines,
        )
    }
}

/**
 * An explanation, never cut short: the page scrolls, and a clipped reason says nothing. It runs
 * from 8 in ([inset]; a line under a row, already inset, passes false) to 8 short of the edge.
 * Its first line's box starts [top] units below what comes before it, placed by its baseline. In
 * a [form], between boxes and buttons, it keeps [FormGap] clear above and below itself.
 */
@Composable
fun Explain(text: CharSequence, modifier: Modifier = Modifier, form: Boolean = false, top: Float = if (form) FormGap else 0f, inset: Boolean = true) {
    val line = rememberWaitingLine(text, busy = false, holdBack = 0) ?: return
    GemText(
        line.shown,
        GemType.InfoBody,
        modifier
            .padding(bottom = gemUnits(if (form) FormGap else 0f))
            .padding(start = gemUnits(if (inset) 8f else 0f), end = gemUnits(8f))
            .hangFrom(top, GemType.InfoBody)
            .then(line.spoken),
        color = LocalPalette.current.text.copy(alpha = Dimmed),
        maxLines = AllLines,
    )
}

/**
 * An explanation standing over a fixed layout's buttons, such as why one of them is greyed: the
 * explanation's voice, dimmed, at a small line's size, so a sentence fits in the strip above the
 * buttons. It hangs from the left of where it is placed and wraps within its width onto a second
 * line, its last line's baseline [baseline] units down, so a longer reason grows upward, away from
 * the buttons, rather than being shrunk. It never takes more than [ReasonLines] lines, so what
 * stands above it can keep clear: a reason that would run longer ends in an ellipsis, so one that
 * carries a name puts its fixed words first and only the name is cut. A screen reader hears it
 * whole. It takes no room of its own; [inner] goes on the text itself, inside that, so a layer
 * there, such as the page's motion fading it, is the text's own size and does not clip it away.
 */
@Composable
fun ReasonLine(text: CharSequence, baseline: Float, modifier: Modifier = Modifier, inner: Modifier = Modifier) {
    val line = rememberWaitingLine(text, busy = false, holdBack = 0) ?: return
    val bottom = gemUnits(baseline)
    GemText(
        line.shown,
        ReasonType,
        modifier
            .layout { measurable, constraints ->
                val placed = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                val last = placed[LastBaseline].takeIf { it != AlignmentLine.Unspecified } ?: placed.height
                layout(placed.width, 0) { placed.place(0, bottom.roundToPx() - last) }
            }
            .then(inner)
            .then(line.spoken),
        color = LocalPalette.current.text.copy(alpha = Dimmed),
        maxLines = ReasonLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** The most lines a [ReasonLine] takes. */
const val ReasonLines = 2

/**
 * How far a [ReasonLine] of [text], [width] units wide, reaches above its last baseline, in units:
 * up to the tops of its first line's capitals and tall letters, shade included. What stands above
 * a reason can keep clear of one that has grown upward.
 */
@Composable
fun reasonReach(text: CharSequence, width: Float): Float {
    val measurer = rememberCanvasMeasurer()
    val style = ReasonType.onCanvas()
    val density = LocalDensity.current
    val unit = with(density) { gemUnits(1f).toPx() }
    val room = with(density) { gemUnits(width).roundToPx() }
    // The em is the size the text draws at, as in hangFrom.
    val em = with(density) { ReasonType.fontSize.toPx() }
    return remember(measurer, text, style, room, unit, em) {
        val words = text as? AnnotatedString ?: AnnotatedString(text.toString())
        val layout = measurer.measure(words, style, overflow = TextOverflow.Ellipsis, maxLines = ReasonLines, constraints = Constraints(maxWidth = room))
        (layout.lastBaseline - layout.firstBaseline + ReasonMarks * em) / unit
    }
}

// How far a reason's capitals and tall letters, with their shade, reach above its baseline, in ems.
private const val ReasonMarks = 0.75f

/**
 * The line in place of content that is not there: 9 in, hanging 16 down, wrapping with its lines
 * close. Standing alone at the top of a list it comes after the list's gap. A [waiting] line
 * counts its dots. [busy] marks the line as standing in for content still being asked
 * for: it holds back for a moment first, so content that comes at once does not flash it, then
 * counts its dots too. [color] greys the line when it gives the reason an entry beside it cannot
 * be used.
 */
@Composable
fun Status(text: CharSequence, modifier: Modifier = Modifier, busy: Boolean = false, color: Color = LocalPalette.current.text) {
    val line = rememberWaitingLine(text, busy, holdBack = if (busy) DotsHoldBack else 0) ?: return
    GemText(
        line.shown,
        StatusType,
        modifier.padding(start = gemUnits(StatusInset)).hangFrom(StatusTop, StatusType).then(line.spoken),
        color = color,
        maxLines = AllLines,
    )
}

/**
 * A button's label while what it started is under way: [stem] with its dots counting, keeping its
 * width as they do, and marked as waiting so the button is heard by the words alone.
 */
@Composable
fun busyLabel(stem: String): AnnotatedString = busyLabel(stem, rememberCountingDots())

/** A busy label showing [dots] of its dots. */
internal fun busyLabel(stem: String, dots: Int): AnnotatedString = marked(dotted(stem, dots), stem)

/**
 * [line] marked as a waiting line, for every role and row that draws it to count its dots. Its
 * text stays [line] as written, ellipsis and all, so anything that shows it as plain text (a
 * notification, a test, a screen reader's fallback) shows it as before.
 */
fun waiting(line: String): AnnotatedString = marked(AnnotatedString(line), line.removeSuffix(Waiting))

/** [line] tagged as a waiting line whose words are [stem]. */
private fun marked(line: AnnotatedString, stem: String): AnnotatedString = buildAnnotatedString {
    append(line)
    addStringAnnotation(WaitingTag, stem, 0, line.length)
}

/** The words of a line marked with [waiting], before its dots; null for any other line. */
fun waitingStem(text: CharSequence): String? =
    (text as? AnnotatedString)?.getStringAnnotations(WaitingTag, 0, text.length)?.firstOrNull()?.item

/**
 * How many dots a waiting line shows now, 0 to [MostDots], counting up every [DotStep] frames and
 * starting over. It is -1 for the first [holdBack] frames, while the line is not yet shown. The
 * count runs on a fixed clock that "remove animations" does not slow, so with that setting on
 * the line shows all its dots and holds them.
 */
@Composable
fun rememberCountingDots(holdBack: Int = 0): Int {
    val still = LocalAnimationsRemoved.current
    val dots by produceState(if (holdBack > 0) -1 else if (still) MostDots else 0, still) {
        for ((wait, next) in dotSteps(holdBack, still)) {
            delay(GemMotion.frames(wait).toLong())
            value = next
        }
    }
    return dots
}

/**
 * The counts a waiting line shows in turn, each with the frames to wait before it: after
 * [holdBack] frames the line shows with none, then it gains a dot every [DotStep], without end.
 * A [still] line shows all its dots once held back, at once if it is not, and ends there.
 */
internal fun dotSteps(holdBack: Int, still: Boolean = false): Sequence<Pair<Int, Int>> = sequence {
    if (still) {
        // Even with no hold-back it sets the count, as a line already counting when the setting
        // comes on keeps the count it had.
        yield(holdBack to MostDots)
        return@sequence
    }
    if (holdBack > 0) yield(holdBack to 0)
    var dots = 0
    while (true) {
        dots = nextDots(dots)
        yield(DotStep to dots)
    }
}

/** [stem] with its dots counting, for a waiting line a role does not draw, such as a row's second line. */
@Composable
fun rememberDotted(stem: String): AnnotatedString = dotted(stem, rememberCountingDots())

/** The words of [text] as heard: a waiting line's words without its dots, any other text as written. */
fun heardWords(text: CharSequence): String = waitingStem(text) ?: text.toString()

/** What a screen reader hears of [text]: for a waiting line its words alone, so a line counting its dots is not announced again and again. */
fun Modifier.heardAsWords(text: CharSequence): Modifier =
    waitingStem(text)?.let { stem -> clearAndSetSemantics { this.text = AnnotatedString(stem) } } ?: this

/** The count after [dots]: one more, back to none after [MostDots]. */
internal fun nextDots(dots: Int): Int = (dots + 1) % (MostDots + 1)

/**
 * A line as drawn, with what a screen reader hears of it: for a waiting line the words alone, so
 * the counting dots neither read out nor make a changing line be announced again and again.
 */
private class ShownLine(val shown: AnnotatedString, val spoken: Modifier)

/**
 * [text] ready to draw, its dots counting if it is a waiting line ([busy], or marked with
 * [waiting]); null for the first [holdBack] frames of a waiting line. Any other text draws as it
 * is, whatever it ends in.
 */
@Composable
private fun rememberWaitingLine(text: CharSequence, busy: Boolean, holdBack: Int): ShownLine? {
    val stem = waitingStem(text) ?: (if (busy) text.toString().removeSuffix(Waiting) else null)
        ?: return ShownLine(text as? AnnotatedString ?: AnnotatedString(text.toString()), Modifier)
    val dots = rememberCountingDots(holdBack)
    if (dots < 0) return null
    return ShownLine(dotted(stem, dots), Modifier.clearAndSetSemantics { this.text = AnnotatedString(stem) })
}

/**
 * [stem] with [dots] dots, and the rest up to [MostDots] laid out but unseen, so the line keeps
 * its width as they count: a wrapped line does not rewrap, and a centred one does not shift.
 */
internal fun dotted(stem: String, dots: Int): AnnotatedString = buildAnnotatedString {
    append(stem)
    append(".".repeat(dots))
    withStyle(SpanStyle(color = Color.Transparent)) { append(".".repeat(MostDots - dots)) }
}
