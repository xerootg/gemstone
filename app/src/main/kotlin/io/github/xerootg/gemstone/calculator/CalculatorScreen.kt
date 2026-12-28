package io.github.xerootg.gemstone.calculator

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import io.github.xerootg.gemstone.motion.gemPress
import io.github.xerootg.gemstone.ui.GemCanvas
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.Status
import io.github.xerootg.gemstone.ui.TypeText
import io.github.xerootg.gemstone.ui.gemUnits
import kotlinx.coroutines.delay
import java.math.BigDecimal

/** The page's sides, in units: the sum and the keys line up with a list's text. */
private const val Side = 18f

/** The least height the page needs, in units: the giant word, the sum, the answer and the keys. */
private const val CanvasHeight = 560f

/** One key row's height, in units. */
private const val KeyRow = 62f

/**
 * The turned page's canvas: as wide as the two key blocks and the gap of one key between them
 * (nine keys of the upright width, plus the sides), and as tall as the keys and the smaller
 * word, sum and answer over them. A turned phone is short, so the word and strip are drawn at
 * [TurnedHeaderScale] of the unit, the answer is at most [TurnedAnswerSize], the gap over the
 * keys is halved and the "copied" room is left out where Android shows that itself: on the reference phone turned (about 356 dp of
 * height) a key comes to about 50 dp, over the 48 dp touch guide.
 */
private const val TurnedWidth = 588f
private const val TurnedCanvasHeight = 447f
private const val TurnedHeaderScale = 0.7f

/** Where the turned page's content starts: under the smaller strip. */
private const val TurnedContentTop = 65f * TurnedHeaderScale

/** The gap between the answer and the keys, in units: upright, and turned. */
private const val KeysGap = 12f
private const val TurnedKeysGap = 6f

/** The answer's largest size, and the widest it may be, in units. */
private const val AnswerSize = 76f
private const val TurnedAnswerSize = 64f
private const val AnswerWidth = 272f - 2 * Side
private const val TurnedAnswerWidth = TurnedWidth - 2 * Side

/** The room under the answer for "copied", in units. */
private const val CopiedRoom = 24f

/** From Android 13 the system shows what was copied itself. */
private val SystemShowsCopy = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/** How long "copied" stands under the answer, in millis. */
private const val CopiedFor = 1500L

/** A key: what it shows, what a screen reader says, what it presses, and whether it is an operator. */
private class Face(val label: String, val said: String, val key: Key, val strong: Boolean = false)

private fun digit(d: Int) = Face("$d", "$d", Key.Digit(d))

private fun op(op: Op, said: String) = Face(op.sign, said, Key.Operator(op), strong = true)

/** The keys, top row first, as a phone's calculator lays them out. */
private val Keys = listOf(
    listOf(Face("c", "clear", Key.Clear), Face("del", "delete", Key.Back), Face("%", "percent", Key.Percent), op(Op.Divide, "divide")),
    listOf(digit(7), digit(8), digit(9), op(Op.Multiply, "times")),
    listOf(digit(4), digit(5), digit(6), op(Op.Subtract, "minus")),
    listOf(digit(1), digit(2), digit(3), op(Op.Add, "plus")),
    listOf(Face("±", "change sign", Key.Sign), digit(0), Face(".", "point", Key.Point), Face("=", "equals", Key.Equals, strong = true)),
)

/** The scientific keys, three to a row, as they stand on the turned page's left block. */
private val ScientificKeys = listOf(
    listOf(Face("(", "open bracket", Key.BracketOpen), Face(")", "close bracket", Key.BracketClose), Face(Sum.PI_TEXT, "pi", Key.Pi)),
    listOf(Face("sin", "sine", Key.Function(Func.Sin)), Face("cos", "cosine", Key.Function(Func.Cos)), Face("tan", "tangent", Key.Function(Func.Tan))),
    listOf(Face("ln", "natural log", Key.Function(Func.Ln)), Face("log", "log base ten", Key.Function(Func.Log)), Face("10ˣ", "ten to the power of", Key.Function(Func.TenPow))),
    listOf(Face("x!", "factorial", Key.Function(Func.Factorial)), Face("x²", "square", Key.Function(Func.Square)), Face("xʸ", "power", Key.Operator(Op.Power), strong = true)),
)

/**
 * The standard keys of the turned page's right block: the upright page's own, with the square
 * root beside the times, the memory keys down the right, and the empty corner after M+. The
 * recall key carries the memory's value, so the block is built for each reading of it.
 */
private fun standardKeys(memory: BigDecimal): List<List<Face?>> = listOf(
    listOf(Face("c", "clear", Key.Clear), Face("del", "delete", Key.Back), Face("±", "change sign", Key.Sign), op(Op.Divide, "divide"), Face("%", "percent", Key.Percent)),
    listOf(digit(7), digit(8), digit(9), op(Op.Multiply, "times"), Face("√", "square root", Key.Function(Func.Sqrt))),
    listOf(digit(4), digit(5), digit(6), op(Op.Subtract, "minus"), Face("MC", "clear memory", Key.MemoryClear)),
    listOf(digit(1), digit(2), digit(3), op(Op.Add, "plus"), Face("MR", "recall memory", Key.Recall(memory))),
    listOf(digit(0), Face(".", "point", Key.Point), Face("=", "equals", Key.Equals, strong = true), Face("M+", "add to memory", Key.MemoryAdd), null),
)

/**
 * The calculator: the sum as typed under the giant word, what it comes to in large light
 * figures, and the keys below. Holding the answer copies it; before Android 13, which says so
 * itself, "copied" stands under it for a moment. Turned sideways, as Windows Phone's calculator
 * turns, the scientific and memory keys join in: the sum and the answer stay at the top, and
 * the keys become one grid, the scientific block on the left and the standard block on the
 * right. The sum and the angle unit carry over the turn; the memory lives in the screen.
 */
@Composable
fun CalculatorScreen() {
    var sum by rememberSaveable(stateSaver = SumSaver) { mutableStateOf(Sum()) }
    var memory by rememberSaveable(stateSaver = MemorySaver) { mutableStateOf(BigDecimal.ZERO) }
    var copied by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(CopiedFor)
            copied = false
        }
    }
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val turned = configuration.screenWidthDp > configuration.screenHeightDp
    val press: (Key) -> Unit = { key ->
        copied = false
        when (key) {
            Key.MemoryClear -> memory = BigDecimal.ZERO
            is Key.MemoryAdd -> currentValue(sum)?.let { memory = memory.add(it, Working) }
            else -> sum = sum.press(key)
        }
    }
    val page: @Composable () -> Unit = {
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.weight(1f))
            SumLine(sum)
            Answer(sum, copied, if (turned) TurnedAnswerWidth else AnswerWidth, if (turned) TurnedAnswerSize else AnswerSize, copiedRoom = !(turned && SystemShowsCopy)) { text ->
                copy(context, text)
                copied = !SystemShowsCopy
            }
            Spacer(Modifier.height(gemUnits(if (turned) TurnedKeysGap else KeysGap)))
            if (turned) {
                TurnedKeypad(sum.angle, memory, press)
            } else {
                Keypad(press)
            }
        }
    }
    // A fixed canvas, so a turned or short phone shrinks the page to fit rather than cutting the keys off.
    if (turned) {
        GemCanvas(TurnedCanvasHeight, width = TurnedWidth, alignment = Alignment.Center, fillHeight = true) {
            GemScreen("calculator", contentTop = TurnedContentTop, headerScale = TurnedHeaderScale) {
                page()
            }
        }
    } else {
        GemCanvas(CanvasHeight, alignment = Alignment.Center, fillHeight = true) {
            GemScreen("calculator") {
                page()
            }
        }
    }
}

/** The sum as typed, dim, right-aligned; empty, it keeps its line so the answer does not jump. */
@Composable
private fun SumLine(sum: Sum) {
    val palette = LocalPalette.current
    val text = if (sum.answered) "" else sum.parts.sumLine()
    TypeText(
        text,
        GemType.Big.copy(color = palette.dim, textAlign = TextAlign.End),
        Modifier.fillMaxWidth().padding(horizontal = gemUnits(Side)),
    )
}

/**
 * The answer: what the sum comes to after equals, or as it is being typed, or why it cannot be
 * worked out. Shrinks to fit the width so a long number is never cut.
 */
@Composable
private fun Answer(sum: Sum, copied: Boolean, width: Float, largest: Float, copiedRoom: Boolean = true, onCopy: (String) -> Unit) {
    val palette = LocalPalette.current
    val reason = sum.error?.let(::reasonFor)
    val value: BigDecimal? = when (val preview = if (sum.answered) null else sum.preview) {
        is Outcome.Value -> preview.value
        else -> null
    }
    val last = sum.parts.lastOrNull()
    val text = when {
        reason != null -> reason
        sum.answered -> sum.parts.single().shown()
        value != null -> shown(value)
        last is Part.Close || last is Part.Open -> sum.parts.sumLine()
        else -> last?.shown() ?: "0"
    }
    // Copied written out in full, never in scientific form, so another app can read it.
    val shownValue = when {
        sum.answered -> (sum.parts.single() as? Part.Number)?.let(::parse)
        value != null -> value
        else -> (last as? Part.Number)?.let(::parse)
    }
    val copyText = shownValue?.let(::typedFrom) ?: text.replace('−', '-')
    val size = if (reason != null) GemType.Big.fontSize.value else answerSize(text, width, largest)
    Column(Modifier.fillMaxWidth().padding(horizontal = gemUnits(Side))) {
        TypeText(
            text,
            GemType.Huge.copy(
                fontSize = size.sp,
                lineHeight = largest.sp,
                textAlign = TextAlign.End,
                color = if (reason != null || sum.answered || value == null) palette.text else palette.dim,
            ),
            Modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite }
                .gemPress(
                    enabled = reason == null,
                    onLongClick = { onCopy(copyText) },
                    onLongClickLabel = "copy",
                    onClick = {},
                ),
        )
        // Kept in place while empty, so the keys do not move when it comes and goes.
        if (copiedRoom) Box(Modifier.fillMaxWidth().height(gemUnits(CopiedRoom)), contentAlignment = Alignment.CenterEnd) {
            if (copied) Status("copied")
        }
    }
}

/** The answer's size: [largest], or smaller so [text] fits in [width] units; a light figure is about half its size wide. */
internal fun answerSize(text: String, width: Float = AnswerWidth, largest: Float = AnswerSize): Float = minOf(largest, width / (text.length * 0.5f).coerceAtLeast(1f))

internal fun reasonFor(outcome: Outcome): String? = when (outcome) {
    Outcome.DivideByZero -> "can't divide by zero"
    Outcome.TooLarge -> "too large to work out"
    Outcome.Invalid -> "invalid input"
    is Outcome.Value -> null
}

/** The keys: digits in the text colour, the rest dimmed, the operators and equals in the heaviest weight. */
@Composable
private fun Keypad(press: (Key) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = gemUnits(Side - 8f))) {
        Keys.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                row.forEach { face -> KeyCell(face, Modifier.weight(1f), press) }
            }
        }
    }
}

/**
 * The turned page's keys: the scientific block on the left and the standard block on the
 * right, with a gap of one key width between them, all of the upright page's key height.
 */
@Composable
private fun TurnedKeypad(angle: Angle, memory: BigDecimal, press: (Key) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = gemUnits(Side - 8f))) {
        KeyBlock(Modifier.weight(3f), ScientificKeys + listOf(listOf(Face(angle.label, angle.said, Key.AngleUnit), null, null)), press)
        Spacer(Modifier.weight(1f))
        KeyBlock(Modifier.weight(5f), standardKeys(memory), press)
    }
}

/** One block of keys: a row of [rows], each key of the row as wide as its block allows. */
@Composable
private fun KeyBlock(modifier: Modifier, rows: List<List<Face?>>, press: (Key) -> Unit) {
    Column(modifier) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { face -> KeyCell(face, Modifier.weight(1f), press) }
            }
        }
    }
}

/** One key as it is drawn, or an empty cell when there is no [face]: digits in the text colour, the rest dimmed, the operators and equals in the heaviest weight. */
@Composable
private fun KeyCell(face: Face?, modifier: Modifier, press: (Key) -> Unit) {
    val palette = LocalPalette.current
    if (face == null) {
        Box(modifier)
        return
    }
    val tone: Color = if (face.key is Key.Digit) palette.text else palette.dim
    Box(
        modifier
            .height(gemUnits(KeyRow))
            .semantics { contentDescription = face.said }
            .gemPress(highlight = palette.text, role = Role.Button) { press(face.key) },
        contentAlignment = Alignment.Center,
    ) {
        TypeText(
            face.label,
            GemType.Big.copy(
                color = tone,
                fontWeight = if (face.strong) FontWeight.Normal else FontWeight.Light,
                textAlign = TextAlign.Center,
            ),
        )
    }
}

private fun copy(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("answer", text))
}

/** Keeps the sum across a turn of the phone and across the app leaving: each part as a line, a number with its exact value after a tab, and the angle unit with the state. */
internal val SumSaver = Saver<Sum, ArrayList<String>>(
    save = { sum ->
        ArrayList(
            listOf("${if (sum.answered) "answered" else "typing"}\t${sum.angle.name}\t${sum.error?.let(::errorName) ?: ""}") + sum.parts.map { part ->
                when (part) {
                    is Part.Operator -> "op\t${part.op.name}"
                    is Part.Number -> "n\t${part.text}\t${part.exact?.toString() ?: ""}"
                    is Part.Open -> "open\t${part.func?.name ?: ""}"
                    Part.Close -> "close"
                }
            },
        )
    },
    restore = { saved ->
        val head = saved.firstOrNull()?.split('\t').orEmpty()
        val angle = head.getOrNull(1)?.let { runCatching { Angle.valueOf(it) }.getOrNull() } ?: Angle.Deg
        val error = head.getOrNull(2)?.let(::errorFrom)
        val parts = saved.drop(1).map { line ->
            val bits = line.split('\t')
            when (bits[0]) {
                "op" -> Part.Operator(Op.valueOf(bits[1]))
                "open" -> Part.Open(bits.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let { runCatching { Func.valueOf(it) }.getOrNull() })
                "close" -> Part.Close
                else -> Part.Number(bits[1], bits.getOrNull(2)?.takeIf { it.isNotEmpty() }?.toBigDecimal())
            }
        }
        Sum(parts, answered = head.firstOrNull() == "answered", error = error, angle = angle)
    },
)

/** The reason a sum gave no answer, as the saver writes it; values are not reasons and are not saved. */
private fun errorName(outcome: Outcome): String? = when (outcome) {
    Outcome.DivideByZero -> "divide"
    Outcome.TooLarge -> "large"
    Outcome.Invalid -> "invalid"
    is Outcome.Value -> null
}

private fun errorFrom(name: String): Outcome? = when (name) {
    "divide" -> Outcome.DivideByZero
    "large" -> Outcome.TooLarge
    "invalid" -> Outcome.Invalid
    else -> null
}

/** Keeps the memory across a turn of the phone and across the app leaving. */
private val MemorySaver = Saver<BigDecimal, String>(
    save = { it.toPlainString() },
    restore = { it.toBigDecimal() },
)
